package io.finty.curvemeow.server;

import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.server.BatchEdits.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * An immutable read set for one player and dimension, including plain group members.
 * Capture it on the server thread before an external edit. Chunk reloads expire the snapshot.
 */
public final class EditSnapshot {
    private final String dimension;
    private final UUID actor;
    private final Map<BlockPos, Snapshot> cells;

    EditSnapshot(String dimension, UUID actor, Map<BlockPos, Snapshot> cells) {
        this.dimension = dimension;
        this.actor = actor;
        this.cells = Map.copyOf(cells);
    }

    public String dimension() {
        return dimension;
    }

    public UUID actor() {
        return actor;
    }

    public Map<BlockPos, Snapshot> cells() {
        return cells;
    }

    /** Uses the same access, material, size and complete-group checks as a batch edit. */
    public static EditSnapshot capture(ServerPlayer player, Iterable<BlockPos> positions) {
        var cells = new LinkedHashMap<BlockPos, Snapshot>();
        for (var pos : positions) {
            cells.computeIfAbsent(pos.immutable(), p -> BatchEdits.read(player, p));
            if (cells.size() > BatchEdits.MAX_TARGETS)
                throw new IllegalArgumentException("Too many snapshot targets");
        }
        if (cells.isEmpty()) throw new IllegalArgumentException("Empty snapshot");
        var level = player.serverLevel();
        var plan = new Plan(WorldQueries.dim(level), player.getUUID(), cells, Map.of());
        BatchEdits.groups(level, plan);
        return new EditSnapshot(plan.dimension(), plan.actor(), plan.before());
    }

    /**
     * Build a normal, undoable restore plan. Pass the expected current snapshot as the receiver:
     * {@code edits.commit(player, expected.restore(saved))}. The entire read set is rechecked at
     * commit, even when only a subset needs writing. An empty change set needs no commit.
     */
    public Plan restore(EditSnapshot saved) {
        if (!actor.equals(saved.actor)
                || !dimension.equals(saved.dimension)
                || !cells.keySet().equals(saved.cells.keySet()))
            throw new IllegalArgumentException("Different snapshot scope");
        var changes = new LinkedHashMap<BlockPos, State>();
        cells.forEach(
                (p, current) -> {
                    var target = saved.cells.get(p);
                    if (current.stamp().epoch() != target.stamp().epoch())
                        throw new Conflict(p);
                    if (!current.state().equals(target.state())) changes.put(p, target.state());
                });
        return new Plan(dimension, actor, cells, changes);
    }
}
