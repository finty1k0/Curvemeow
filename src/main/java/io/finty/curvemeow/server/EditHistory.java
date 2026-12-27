package io.finty.curvemeow.server;

import com.mojang.logging.LogUtils;

import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.server.BatchEdits.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Server-side access to the editor's histories and notifications from all batch sessions. An
 * integration can listen for successful changes and remember the session and transaction id. Use
 * {@link BatchEdits#undoTracked(ServerPlayer, UUID)} or {@link BatchEdits#redoTracked(ServerPlayer,
 * UUID)} to replay only the expected entry. Keep histories scoped to the running player session.
 * Draft changes never enter these stacks.
 */
public final class EditHistory {
    private EditHistory() {}

    public enum Action {
        COMMIT,
        UNDO,
        REDO
    }

    /**
     * One successful transition, in the direction actually applied. The id survives undo and redo.
     * Both snapshots include unchanged dependencies. Only changed positions were written. The
     * optional group id identifies the binding requested by the caller.
     */
    public record Transaction(
            UUID id, EditSnapshot before, EditSnapshot after, Set<BlockPos> changed, UUID group) {
        public Transaction {
            changed = Set.copyOf(changed);
        }

        Plan reverse() {
            var targets = new LinkedHashMap<BlockPos, State>();
            for (var p : changed) targets.put(p, before.cells().get(p).state());
            return new Plan(after.dimension(), after.actor(), after.cells(), targets);
        }

        // Only an exact predecessor (including the old stamp) may follow a restored revision.
        Transaction relink(EditSnapshot previous, EditSnapshot current) {
            if (!after.dimension().equals(previous.dimension())
                    || !after.actor().equals(previous.actor())) return this;
            Map<BlockPos, Snapshot> cells = null;
            for (var e : previous.cells().entrySet()) {
                var p = e.getKey();
                var replacement = current.cells().get(p);
                var expected = after.cells().get(p);
                if (replacement.equals(e.getValue())
                        || expected == null
                        || !expected.matchesReload(e.getValue())) continue;
                if (cells == null) cells = new HashMap<>(after.cells());
                cells.put(p, replacement);
            }
            if (cells == null) return this;
            var updated = new EditSnapshot(after.dimension(), after.actor(), cells);
            return new Transaction(id, before, updated, changed, group);
        }

        public Result result() {
            List<CellVersion> members =
                    group == null
                            ? List.of()
                            : after.cells().values().stream()
                                    .filter(
                                            s ->
                                                    s.state().group() != null
                                                            && group.equals(s.state().group().id()))
                                    .map(Snapshot::stamp)
                                    .sorted(Comparator.comparing(CellVersion::pos))
                                    .toList();
            return new Result(changed.size(), group, members);
        }
    }

    @FunctionalInterface
    public interface Listener {
        void onChange(ServerPlayer player, BatchEdits session, Action action, Transaction change);
    }

    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private static final Map<ServerPlayer, BatchEdits> ordinary = new WeakHashMap<>();
    private static final Map<ServerPlayer, BatchEdits> selections = new WeakHashMap<>();
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final ThreadLocal<Boolean> notifying = new ThreadLocal<>();

    /** The player's normal editor and voxel history. Add-ons may also own separate BatchEdits. */
    public static BatchEdits ordinary(ServerPlayer player) {
        checkThread(player);
        return ordinary.computeIfAbsent(player, k -> new BatchEdits(32, k.getUUID()));
    }

    /** The player's multi-block editor history, including decals across blocks. */
    public static BatchEdits selection(ServerPlayer player) {
        checkThread(player);
        return selections.computeIfAbsent(player, k -> new BatchEdits(8, k.getUUID()));
    }

    /**
     * Observe completed transactions on the server thread. The stacks are already updated. Schedule
     * any further edits after the callback. Close the subscription to unregister.
     */
    public static Subscription listen(Listener listener) {
        Objects.requireNonNull(listener);
        Listener registration = listener::onChange;
        listeners.add(registration);
        return () -> listeners.remove(registration);
    }

    private static void checkThread(ServerPlayer player) {
        if (!player.serverLevel().getServer().isSameThread())
            throw new IllegalStateException("Server thread required");
    }

    static void checkWrite(ServerPlayer player, UUID owner) {
        checkThread(player);
        if (owner != null && !owner.equals(player.getUUID()))
            throw new IllegalArgumentException("History belongs to another player");
        if (EditTasks.busy(player))
            throw new IllegalStateException("An edit is already in progress");
        if (notifying.get() != null)
            throw new IllegalStateException("Cannot edit during a history notification");
    }

    static void publish(
            ServerPlayer player, BatchEdits session, Action action, Transaction change) {
        if (listeners.isEmpty()) return;
        notifying.set(true);
        try {
            for (var listener : listeners) {
                try {
                    listener.onChange(player, session, action, change);
                } catch (RuntimeException e) {
                    LogUtils.getLogger()
                            .error("Curvemeow history listener failed for {}", change.id(), e);
                }
            }
        } finally {
            notifying.remove();
        }
    }
}
