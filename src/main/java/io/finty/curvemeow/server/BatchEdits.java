package io.finty.curvemeow.server;

import static io.finty.curvemeow.forge.WorldQueries.dim;
import static io.finty.curvemeow.server.BatchValidation.require;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.server.EditHistory.Action;
import io.finty.curvemeow.server.EditHistory.Transaction;
import io.finty.curvemeow.templates.*;
import io.finty.curvemeow.templates.Mpd.Group;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** One bounded undo/redo history per caller session. All access is on the server thread. */
public final class BatchEdits {
    public static final int MAX_TARGETS = 256;

    public record State(BlockState block, Design design, Group group, Surface.Binding surface) {
        public State(BlockState block, Design design, Group group) {
            this(block, design, group, null);
        }

        public State {
            Objects.requireNonNull(block);
            if (design == null) design = Design.CUBE;
            if (block.is(Blocks.AIR))
                require(group == null && design.equals(Design.CUBE), "Air cannot carry metadata");
            else require(Materials.allowed(block.getBlock()), "Unsupported material");
        }

        public State grouped(Group g) {
            return new State(block, design, g, surface);
        }
    }

    public record Snapshot(State state, CellVersion stamp) {
        // Loaded revisions stay strict. Only plain, ungrouped cubes lose their revision on unload.
        boolean matchesReload(Snapshot current) {
            if (stamp.epoch() == current.stamp.epoch()) return equals(current);
            return stamp.epoch() != 0
                    && stamp.pos().equals(current.stamp.pos())
                    && stamp.block().equals(current.stamp.block())
                    && state.block.equals(current.state.block)
                    && Objects.equals(state.group, current.state.group)
                    && Objects.equals(state.surface, current.state.surface)
                    && state.design.sameContent(current.state.design)
                    && (stamp.revision() == current.stamp.revision()
                            || current.stamp.revision() == 0
                                    && state.group == null
                                    && state.design.equals(Design.CUBE));
        }
    }

    public record Plan(
            String dimension,
            UUID actor,
            Map<BlockPos, Snapshot> before,
            Map<BlockPos, State> after) {
        public Plan {
            require(before.keySet().containsAll(after.keySet()), "Invalid batch targets");
            before = freeze(before);
            after = freeze(after);
        }

        private static <T> Map<BlockPos, T> freeze(Map<BlockPos, T> source) {
            if (source.keySet().stream().noneMatch(p -> p instanceof BlockPos.MutableBlockPos))
                return Map.copyOf(source);
            var copy = new HashMap<BlockPos, T>();
            source.forEach((p, value) -> copy.put(p.immutable(), value));
            return Map.copyOf(copy);
        }
    }

    /** Binding returned from the verified post-write snapshot, including an empty former group. */
    public record Result(int count, UUID group, List<CellVersion> members) {}

    public static final class Conflict extends IllegalArgumentException {
        final BlockPos pos;

        Conflict(BlockPos p) {
            super("World changed at " + p.toShortString() + ". Refresh preview");
            pos = p.immutable();
        }

        public BlockPos position() {
            return pos;
        }
    }

    private final LinkedList<Transaction> history = new LinkedList<>();
    private final LinkedList<Transaction> future = new LinkedList<>();
    private final int capacity;
    private final UUID owner;

    public BatchEdits() {
        this(8);
    }

    public BatchEdits(int capacity) {
        this(capacity, null);
    }

    BatchEdits(int capacity, UUID owner) {
        require(capacity > 0, "History capacity must be positive");
        this.capacity = capacity;
        this.owner = owner;
    }

    static Snapshot expected(ServerPlayer player, CellVersion target) {
        return BatchValidation.expected(player, target);
    }

    public static Snapshot read(ServerPlayer player, BlockPos p) {
        return BatchValidation.read(player, p);
    }

    public static Set<BlockPos> members(ServerLevel level, UUID id) {
        return BatchValidation.members(level, id);
    }

    public static void validate(ServerPlayer player, Plan plan) {
        BatchValidation.validate(player, plan);
    }

    /** Preflight a loaded page of a larger preview. Check the combined groups separately. */
    public static void validatePage(ServerPlayer player, Plan page) {
        BatchValidation.validatePage(player, page);
    }

    /** Validate membership against storage once all pages have been assembled. */
    public static void validateGroups(ServerPlayer player, Plan plan) {
        BatchValidation.validateGroups(player, plan);
    }

    static void publish(ServerLevel level, Map<BlockPos, State> next) {
        BatchExecutor.publish(level, next);
    }

    /**
     * Large interactive commits share the very same history and listener as synchronous callers.
     */
    public UUID submit(
            ServerPlayer player,
            Plan plan,
            UUID group,
            java.util.function.Consumer<EditTasks.Progress> callback) {
        EditHistory.checkWrite(player, owner);
        return EditTasks.start(
                player,
                BatchExecutor.preserveUnchangedSurfaces(plan),
                group,
                entry -> remember(player, entry),
                callback);
    }

    public UUID submitReplay(
            ServerPlayer player,
            boolean redo,
            UUID expected,
            java.util.function.Consumer<EditTasks.Progress> callback) {
        EditHistory.checkWrite(player, owner);
        var source = redo ? future : history;
        var destination = redo ? history : future;
        var last = source.peek();
        if (last == null || !last.id().equals(expected))
            throw new IllegalArgumentException("History entry changed");
        return EditTasks.start(
                player,
                last.reverse(),
                last.group(),
                entry -> {
                    var restored =
                            new Transaction(
                                    last.id(),
                                    entry.before(),
                                    entry.after(),
                                    entry.changed(),
                                    entry.group());
                    source.pop();
                    relink(source, last.before(), restored.after());
                    destination.push(restored);
                    EditHistory.publish(player, this, redo ? Action.REDO : Action.UNDO, restored);
                },
                callback);
    }

    private void remember(ServerPlayer player, Transaction entry) {
        history.push(entry);
        if (history.size() > capacity) history.removeLast();
        future.clear();
        EditHistory.publish(player, this, Action.COMMIT, entry);
    }

    public int commit(ServerPlayer player, Plan plan) {
        return commitTracked(player, plan, null).count();
    }

    public Result commitTracked(ServerPlayer player, Plan plan, UUID group) {
        EditHistory.checkWrite(player, owner);
        plan = BatchExecutor.preserveUnchangedSurfaces(plan);
        var entry = BatchExecutor.apply(player, plan, group, UUID.randomUUID());
        remember(player, entry);
        return entry.result();
    }

    /** Most recent applied transaction. Inspect its id before requesting a specific undo. */
    public Optional<Transaction> peekUndo() {
        return Optional.ofNullable(history.peek());
    }

    /** Most recent undo, in its applied direction. Redo reverses this transition. */
    public Optional<Transaction> peekRedo() {
        return Optional.ofNullable(future.peek());
    }

    int undoSelection(ServerPlayer player, Set<BlockPos> positions) {
        if (history.isEmpty() || !history.peek().after().cells().keySet().equals(positions))
            throw new Problem("edit.volume_undo");
        return undo(player);
    }

    public int undo(ServerPlayer player) {
        return undoTracked(player).count();
    }

    public Result undoTracked(ServerPlayer player) {
        return replay(player, Action.UNDO, null);
    }

    /** Reject a stale caller instead of undoing a different edit. */
    public Result undoTracked(ServerPlayer player, UUID expectedId) {
        return replay(player, Action.UNDO, Objects.requireNonNull(expectedId));
    }

    public int redo(ServerPlayer player) {
        return redoTracked(player).count();
    }

    public Result redoTracked(ServerPlayer player) {
        return replay(player, Action.REDO, null);
    }

    public Result redoTracked(ServerPlayer player, UUID expectedId) {
        return replay(player, Action.REDO, Objects.requireNonNull(expectedId));
    }

    private Result replay(ServerPlayer player, Action action, UUID expectedId) {
        EditHistory.checkWrite(player, owner);
        var source = action == Action.UNDO ? history : future;
        var destination = action == Action.UNDO ? future : history;
        var last = source.peek();
        if (last == null || !last.after().dimension().equals(dim(player.serverLevel())))
            throw new Problem(action == Action.UNDO ? "edit.undo" : "edit.redo");
        require(expectedId == null || expectedId.equals(last.id()), "History entry changed");
        var restored = BatchExecutor.apply(player, last.reverse(), last.group(), last.id());
        source.pop();
        relink(source, last.before(), restored.after());
        destination.push(restored);
        EditHistory.publish(player, this, action, restored);
        return restored.result();
    }

    /**
     * After a trusted external undo, reconnect exact predecessors to their new revisions. Supply
     * the snapshot taken before the external edit. The whole set must already be restored,
     * including designs, decals, groups and chunk epochs. This never writes the world.
     *
     * @return the number of undo and redo entries whose expected revisions changed
     */
    public int rebase(ServerPlayer player, EditSnapshot saved) {
        EditHistory.checkWrite(player, owner);
        var current = EditSnapshot.capture(player, saved.cells().keySet());
        var differences = current.restore(saved).after();
        if (!differences.isEmpty()) throw new Conflict(differences.keySet().iterator().next());
        return relink(history, saved, current) + relink(future, saved, current);
    }

    /**
     * Reconnect verified pages of a trusted external restore after releasing the write lock. Both
     * maps must come from read() in this player's dimension. Only entries whose full old content
     * and revision match the history can move to the restored stamp. No chunk is loaded.
     */
    public int rebaseRestored(
            ServerPlayer player,
            String dimension,
            Map<BlockPos, Snapshot> original,
            Map<BlockPos, Snapshot> restored) {
        EditHistory.checkWrite(player, owner);
        require(
                dimension.equals(dim(player.serverLevel()))
                        && original.keySet().equals(restored.keySet()),
                "Different snapshot scope");
        original.forEach(
                (pos, first) -> {
                    var last = restored.get(pos);
                    if (!pos.equals(first.stamp.pos())
                            || !pos.equals(last.stamp.pos())
                            || first.stamp.epoch() == 0
                            || last.stamp.epoch() == 0
                            || !first.state.block.equals(last.state.block)
                            || !Objects.equals(first.state.group, last.state.group)
                            || !Objects.equals(first.state.surface, last.state.surface)
                            || !first.state.design.sameContent(last.state.design))
                        throw new Conflict(pos);
                });
        var before = new EditSnapshot(dimension, player.getUUID(), original);
        var after = new EditSnapshot(dimension, player.getUUID(), restored);
        return relink(history, before, after) + relink(future, before, after);
    }

    private static int relink(
            List<Transaction> stack, EditSnapshot previous, EditSnapshot current) {
        int count = 0;
        for (var it = stack.listIterator(); it.hasNext(); ) {
            var entry = it.next();
            var updated = entry.relink(previous, current);
            if (entry != updated) {
                it.set(updated);
                count++;
            }
        }
        return count;
    }
}
