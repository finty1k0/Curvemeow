package io.finty.curvemeow.server;

import static io.finty.curvemeow.forge.WorldQueries.*;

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
import net.minecraft.world.phys.AABB;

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

        @Deprecated
        public io.finty.curvemeow.sync.Wire.Target version() {
            return io.finty.curvemeow.sync.Wire.Target.from(stamp);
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
        Snapshot actual = read(player, target.pos());
        if (!actual.stamp.equals(target)) throw new Conflict(target.pos());
        return actual;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    public static Snapshot read(ServerPlayer player, BlockPos p) {
        ServerLevel l = player.serverLevel();
        require(
                l.getServer().isSameThread() && player.isCreative() && player.isAlive(),
                "Creative server thread required");
        if (!l.isInWorldBounds(p) || !l.hasChunkAt(p) || !l.getWorldBorder().isWithinBounds(p))
            throw new Problem("edit.bounds");
        if (!l.mayInteract(player, p)) throw new Problem("edit.access");
        var block = l.getBlockState(p);
        if (!block.is(Blocks.AIR) && !Materials.allowed(block.getBlock()))
            throw new Problem("edit.material", p.toShortString());
        CellVersion version = CellVersion.at(l, p);
        if (version.epoch() == 0) throw new Problem("edit.bounds");
        var group = Cells.of(l).group(p);
        var stored = WorldStorage.store(l).region(WorldStorage.region(l, p)).get(Coordinates.v(p));
        require(
                stored == null
                        || stored.revision() == version.revision()
                                && stored.block().equals(version.block())
                                && Objects.equals(stored.group(), group),
                "Mismatched storage at " + p);
        var cell = Cells.of(l).at(p);
        return new Snapshot(
                new State(
                        l.getBlockState(p),
                        current(l, p),
                        group,
                        cell == null ? null : cell.surface()),
                version);
    }

    public static Set<BlockPos> members(ServerLevel l, UUID id) {
        require(l.getServer().isSameThread(), "Server thread required");
        Set<BlockPos> positions = new HashSet<>();
        WorldStorage.store(l).members(dim(l), id).keySet().forEach(v -> positions.add(pos(v)));
        return Set.copyOf(positions);
    }

    static void groups(ServerLevel l, Plan plan) {
        Map<UUID, Set<BlockPos>> prior = new HashMap<>(), next = new HashMap<>();
        Map<UUID, Group> sizes = new HashMap<>();
        plan.before.forEach(
                (p, s) -> {
                    Group old = s.state.group, g = plan.after.getOrDefault(p, s.state).group;
                    if (old != null) prior.computeIfAbsent(old.id(), k -> new HashSet<>()).add(p);
                    if (g != null) {
                        next.computeIfAbsent(g.id(), k -> new HashSet<>()).add(p);
                        require(
                                sizes.computeIfAbsent(g.id(), k -> g).equals(g),
                                "Inconsistent group size");
                    }
                });
        Set<UUID> ids = new HashSet<>(prior.keySet());
        ids.addAll(next.keySet());
        for (UUID id : ids) {
            require(
                    members(l, id).equals(prior.getOrDefault(id, Set.of())),
                    "Incomplete group " + id);
            if (next.containsKey(id))
                require(next.get(id).size() == sizes.get(id).size(), "Incomplete new group " + id);
        }
    }

    private static int bytes(Design d) {
        if (d.equals(Design.CUBE)) return 0;
        String text = Mpd.template(d, !d.history().isEmpty());
        // Validate bindings, histories and the exact representation that will be sent to clients.
        require(Mpd.read(text).design().sameContent(d), "Design does not round-trip");
        return text.length();
    }

    private static boolean blocked(ServerLevel l, BlockPos p, Design design) {
        var hull = HullCache.hull(design.shape().mesh());
        for (var e :
                l.getEntities(
                        (net.minecraft.world.entity.Entity) null,
                        new AABB(p),
                        e -> e.isAlive() && !e.isSpectator() && !e.noPhysics))
            if (hull.overlaps(Coordinates.box(e.getBoundingBox()).move(Coordinates.v(p).mul(-1))))
                return true;
        return false;
    }

    public static void validate(ServerPlayer player, Plan plan) {
        if (plan.before.size() > MAX_TARGETS) {
            for (var part : parts(plan)) validatePart(player, part);
        } else validatePart(player, plan);
        groups(player.serverLevel(), plan);
    }

    static List<Plan> parts(Plan plan) {
        var chunks = new TreeMap<Long, List<BlockPos>>();
        for (var p : plan.before.keySet())
            chunks.computeIfAbsent(
                            net.minecraft.core.SectionPos.asLong(
                                    p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4),
                            k -> new ArrayList<>())
                    .add(p);
        var result = new ArrayList<Plan>();
        for (var list : chunks.values()) {
            list.sort(BlockPos::compareTo);
            for (int i = 0; i < list.size(); i += MAX_TARGETS) {
                var before = new LinkedHashMap<BlockPos, Snapshot>();
                var after = new LinkedHashMap<BlockPos, State>();
                for (var p : list.subList(i, Math.min(list.size(), i + MAX_TARGETS))) {
                    before.put(p, plan.before.get(p));
                    if (plan.after.containsKey(p)) after.put(p, plan.after.get(p));
                }
                result.add(new Plan(plan.dimension, plan.actor, before, after));
            }
        }
        return result;
    }

    /** Preflight a loaded page of a larger preview. Check the combined groups separately. */
    public static void validatePage(ServerPlayer player, Plan page) {
        require(page.before.size() <= MAX_TARGETS, "Oversized preview page");
        validatePart(player, page, true);
    }

    /** Validate membership against storage once all pages have been assembled. */
    public static void validateGroups(ServerPlayer player, Plan plan) {
        var level = player.serverLevel();
        require(
                level.getServer().isSameThread()
                        && plan.actor.equals(player.getUUID())
                        && plan.dimension.equals(dim(level)),
                "Player or dimension changed");
        groups(level, plan);
    }

    static void validatePart(ServerPlayer player, Plan plan) {
        validatePart(player, plan, false);
    }

    static void validatePart(ServerPlayer player, Plan plan, boolean allowReload) {
        ServerLevel l = player.serverLevel();
        require(
                l.getServer().isSameThread()
                        && plan.actor.equals(player.getUUID())
                        && plan.dimension.equals(dim(l)),
                "Player or dimension changed");
        int cost = 0;
        for (var e : plan.before.entrySet()) {
            BlockPos p = e.getKey();
            var actual = read(player, p);
            if (!(allowReload ? e.getValue().matchesReload(actual) : e.getValue().equals(actual)))
                throw new Conflict(p);
            State old = e.getValue().state, target = plan.after.get(p);
            if (target == null) continue;
            if (target.surface != null)
                require(
                        !target.design.equals(Design.CUBE)
                                && target.surface.matches(Coordinates.v(p), target.design),
                        "Invalid surface member");
            require(
                    old.block.is(Blocks.AIR)
                            || target.block.is(Blocks.AIR)
                            || old.block.equals(target.block)
                            || old.group != null
                            || target.group != null,
                    "Occupied by another material");
            if (!target.design.decals().isEmpty() && !old.design.equals(target.design)) {
                for (var layer : target.design.decals()) {
                    var id = layer.style().material();
                    if (!id.startsWith("#") && !old.design.decals().contains(layer))
                        Materials.decalBlock(id);
                }
                io.finty.curvemeow.decoration.SurfacePartition.bake(
                        target.design.shape(), target.design.decals());
            }
            if (!target.block.isAir() && blocked(l, p, target.design))
                throw new Problem("edit.overlap");
            cost += bytes(old.design) + bytes(target.design);
            if (cost > 8 << 20) throw new Problem("edit.limit");
        }
    }

    // Preflight the entire read set, including unchanged cells, before any world mutation.
    private static Transaction apply(ServerPlayer player, Plan plan, UUID group, UUID id) {
        require(!plan.after.isEmpty(), "Nothing to change");
        validate(player, plan);
        ServerLevel level = player.serverLevel();
        Map<BlockPos, State> restore = new LinkedHashMap<>();
        plan.after.keySet().forEach(p -> restore.put(p, plan.before.get(p).state));
        try {
            if (plan.after.size() > MAX_TARGETS) {
                for (var part : parts(plan)) if (!part.after.isEmpty()) publish(level, part.after);
            } else publish(level, plan.after);
            var expected = new LinkedHashMap<BlockPos, Snapshot>();
            plan.before.forEach(
                    (p, s) -> {
                        var now = read(player, p);
                        require(
                                now.state.equals(plan.after.getOrDefault(p, s.state)),
                                "Block changed during placement");
                        expected.put(p, now);
                    });
            return new Transaction(
                    id,
                    new EditSnapshot(plan.dimension, plan.actor, plan.before),
                    new EditSnapshot(plan.dimension, plan.actor, expected),
                    plan.after.keySet(),
                    group);
        } catch (RuntimeException failure) {
            try {
                publish(level, restore);
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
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
                preserveUnchangedSurfaces(plan),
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
        plan = preserveUnchangedSurfaces(plan);
        var entry = apply(player, plan, group, UUID.randomUUID());
        remember(player, entry);
        return entry.result();
    }

    // Preserve links on paint, material or group changes. Replay restores exact captured states.
    private static Plan preserveUnchangedSurfaces(Plan plan) {
        Map<BlockPos, State> revised = null;
        for (var e : plan.after.entrySet()) {
            var p = e.getKey();
            var state = e.getValue();
            var previous = plan.before.get(p).state;
            if (previous.surface == null
                    || state.surface != null
                    || state.design.equals(Design.CUBE)
                    || !previous.design.shape().mesh().equals(state.design.shape().mesh()))
                continue;
            if (revised == null) revised = new HashMap<>(plan.after);
            revised.put(p, new State(state.block, state.design, state.group, previous.surface));
        }
        return revised == null ? plan : new Plan(plan.dimension, plan.actor, plan.before, revised);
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
        var restored = apply(player, last.reverse(), last.group(), last.id());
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

    static void publish(ServerLevel level, Map<BlockPos, State> next) {
        var cells = Cells.of(level);
        var changes = new LinkedHashMap<BlockPos, Cells.Cell>();
        next.forEach(
                (p, s) ->
                        changes.put(
                                p,
                                s.design.equals(Design.CUBE)
                                        ? null
                                        : new Cells.Cell(
                                                s.block.getBlock(),
                                                s.design,
                                                cells.revision(p) + 1,
                                                s.surface)));
        next.forEach((p, s) -> WorldSync.place(level, p, s.block));
        next.forEach((p, s) -> cells.group(p, s.group));
        WorldSync.publish(level, changes);
        next.forEach((p, s) -> level.updateNeighborsAt(p, s.block.getBlock()));
    }
}
