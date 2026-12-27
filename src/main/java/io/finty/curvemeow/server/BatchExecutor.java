package io.finty.curvemeow.server;

import static io.finty.curvemeow.server.BatchEdits.MAX_TARGETS;
import static io.finty.curvemeow.server.BatchValidation.require;

import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.server.BatchEdits.*;
import io.finty.curvemeow.server.EditHistory.Transaction;
import io.finty.curvemeow.templates.Design;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;

import java.util.*;
import java.util.function.Function;

/** World mutation and post-write verification shared by immediate and journaled edits. */
final class BatchExecutor {
    private BatchExecutor() {}

    // Preserve links on paint, material or group changes. Replay restores exact captured states.
    static Plan preserveUnchangedSurfaces(Plan plan) {
        Map<BlockPos, State> revised = null;
        for (var e : plan.after().entrySet()) {
            var p = e.getKey();
            var state = e.getValue();
            var previous = plan.before().get(p).state();
            if (previous.surface() == null
                    || state.surface() != null
                    || state.design().equals(Design.CUBE)
                    || !previous.design().shape().mesh().equals(state.design().shape().mesh()))
                continue;
            if (revised == null) revised = new HashMap<>(plan.after());
            revised.put(
                    p, new State(state.block(), state.design(), state.group(), previous.surface()));
        }
        return revised == null
                ? plan
                : new Plan(plan.dimension(), plan.actor(), plan.before(), revised);
    }

    // Preflight the entire read set, including unchanged cells, before any world mutation.
    static Transaction apply(ServerPlayer player, Plan plan, UUID group, UUID id) {
        require(!plan.after().isEmpty(), "Nothing to change");
        BatchValidation.validate(player, plan);
        ServerLevel level = player.serverLevel();
        Map<BlockPos, State> restore = new LinkedHashMap<>();
        plan.after().keySet().forEach(p -> restore.put(p, plan.before().get(p).state()));
        try {
            if (plan.after().size() > MAX_TARGETS) {
                for (var part : BatchValidation.parts(plan))
                    if (!part.after().isEmpty()) publish(level, part.after());
            } else publish(level, plan.after());
            var expected = new LinkedHashMap<BlockPos, Snapshot>();
            observe(
                    player,
                    plan,
                    expected,
                    p -> new IllegalArgumentException("Block changed during placement"));
            return verified(id, plan, expected, group);
        } catch (RuntimeException failure) {
            try {
                publish(level, restore);
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    // Include dependencies in the observed snapshot even when no write was requested there.
    static void observe(
            ServerPlayer player,
            Plan page,
            Map<BlockPos, Snapshot> observed,
            Function<BlockPos, ? extends RuntimeException> mismatch) {
        page.before()
                .forEach(
                        (pos, previous) -> {
                            var actual = BatchValidation.read(player, pos);
                            if (!actual.state()
                                    .equals(page.after().getOrDefault(pos, previous.state())))
                                throw mismatch.apply(pos);
                            observed.put(pos, actual);
                        });
    }

    static Transaction verified(UUID id, Plan plan, Map<BlockPos, Snapshot> observed, UUID group) {
        return new Transaction(
                id,
                new EditSnapshot(plan.dimension(), plan.actor(), plan.before()),
                new EditSnapshot(plan.dimension(), plan.actor(), observed),
                plan.after().keySet(),
                group);
    }

    static void publish(ServerLevel level, Map<BlockPos, State> next) {
        var cells = Cells.of(level);
        var changes = new LinkedHashMap<BlockPos, Cells.Cell>();
        next.forEach(
                (p, s) ->
                        changes.put(
                                p,
                                s.design().equals(Design.CUBE)
                                        ? null
                                        : new Cells.Cell(
                                                s.block().getBlock(),
                                                s.design(),
                                                cells.revision(p) + 1,
                                                s.surface())));
        next.forEach((p, s) -> WorldSync.place(level, p, s.block()));
        next.forEach((p, s) -> cells.group(p, s.group()));
        WorldSync.publish(level, changes);
        next.forEach((p, s) -> level.updateNeighborsAt(p, s.block().getBlock()));
    }
}
