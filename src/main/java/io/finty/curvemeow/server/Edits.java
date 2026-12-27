package io.finty.curvemeow.server;

import static io.finty.curvemeow.forge.WorldQueries.*;
import static io.finty.curvemeow.sync.Wire.*;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.Messages;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.item.TemplateData;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;

import java.util.*;

public final class Edits {
    private static final Map<ServerPlayer, Map<UUID, Reply>> seen = new WeakHashMap<>();

    private static void check(boolean ok, String message, Object... args) {
        if (!ok) throw new Problem(message, args);
    }

    public static void handle(ServerPlayer player, Request r) {
        if (!VolumeJobs.accept(player, r)) Wire.send(player, evaluate(player, r));
    }

    static Reply evaluate(ServerPlayer player, Request r) {
        ServerLevel l = player.serverLevel();
        Map<UUID, Reply> recent = seen.computeIfAbsent(player, k -> new LinkedHashMap<>());
        if (recent.containsKey(r.id())) return recent.get(r.id());
        Reply reply = execute(player, l, r);
        recent.put(r.id(), reply);
        if (recent.size() > 64) recent.remove(recent.keySet().iterator().next());
        return reply;
    }

    private static Reply execute(ServerPlayer player, ServerLevel l, Request r) {
        Reply reply;
        try {
            check(player.isCreative() && dim(l).equals(r.dimension()), "edit.mode");
            if (r.action() == Action.UNDO || r.action() == Action.VOLUME_UNDO) {
                try {
                    if (EditorUndo.handle(player))
                        return new Reply(
                                r.id(),
                                r.dimension(),
                                Messages.text("reply.undo"),
                                Status.OK,
                                null,
                                0,
                                List.of());
                } catch (RuntimeException failure) {
                    return new Reply(
                            r.id(),
                            r.dimension(),
                            Messages.text("edit.undo"),
                            Status.REJECTED,
                            null,
                            0,
                            List.of());
                }
            }
            if ((r.action() == Action.DECAL && r.targets().size() > 1)
                    || r.action() == Action.VOLUME_CUT
                    || r.action() == Action.VOLUME_ADD
                    || r.action() == Action.VOLUME_UNDO) return VolumeEdits.execute(player, r);
            BatchEdits edits = EditHistory.ordinary(player);
            if (r.action() == Action.VOXEL) {
                int count = VoxelEdits.apply(player, r, edits);
                return new Reply(
                        r.id(),
                        dim(l),
                        Messages.text("reply.commit", count),
                        Status.OK,
                        null,
                        0,
                        List.of());
            }
            if (r.action() == Action.UNKNOWN) throw new Problem("edit.unknown");
            if (r.action() == Action.UNDO) {
                edits.undo(player);
                return new Reply(
                        r.id(), dim(l), Messages.text("reply.undo"), Status.OK, null, 0, List.of());
            }
            var before = new LinkedHashMap<BlockPos, BatchEdits.Snapshot>();
            var versions = r.targets();
            check(!versions.isEmpty(), "edit.targets");
            for (var t : versions) {
                var snap = BatchEdits.expected(player, t);
                check(!snap.state().block().isAir(), "edit.material", t.pos().toShortString());
                check(
                        r.action() == Action.SAVE_TEMPLATE || snap.state().group() == null,
                        "edit.volume_group");
                check(before.put(t.pos(), snap) == null, "edit.duplicate");
            }
            Map<BlockPos, Design> changes;
            var surfaces = new HashMap<BlockPos, Surface>();
            if (r.action() == Action.DECAL) {
                var p = versions.get(0).pos();
                changes = Map.of(p, DecalEdits.resolve(r, before).get(p).design());
            } else if (r.action() == Action.SAVE_TEMPLATE || r.action() == Action.APPLY_TEMPLATE) {
                check(versions.size() == 1, "edit.targets");
                String ref = TemplateData.reference(player);
                check(r.text().startsWith(ref), "tool.changed");
                BlockPos pos = versions.get(0).pos();
                var stack = player.getMainHandItem();
                Design current = current(l, pos);
                if (r.action() == Action.SAVE_TEMPLATE) {
                    String name = r.text().substring(ref.length()).strip();
                    TemplateData.save(stack, current, name);
                    player.getInventory().setChanged();
                    player.inventoryMenu.broadcastChanges();
                    return new Reply(
                            r.id(),
                            dim(l),
                            Messages.text("tool.saved", name),
                            Status.OK,
                            null,
                            0,
                            List.of());
                }
                changes = Map.of(pos, TemplateData.read(stack).apply(current));
            } else changes = EditOperations.resolve(l, r, surfaces);
            check(changes.keySet().equals(before.keySet()), "edit.changed");
            var after = new LinkedHashMap<BlockPos, BatchEdits.State>();
            changes.forEach(
                    (p, d) ->
                            after.put(
                                    p,
                                    new BatchEdits.State(
                                            before.get(p).state().block(),
                                            d,
                                            null,
                                            surfaces.containsKey(p)
                                                    ? surfaces.get(p)
                                                            .bind(
                                                                    io.finty.curvemeow.forge
                                                                            .Coordinates.v(p),
                                                                    d)
                                                    : null)));
            int count =
                    edits.commit(
                            player, new BatchEdits.Plan(dim(l), player.getUUID(), before, after));
            reply =
                    new Reply(
                            r.id(),
                            dim(l),
                            Messages.text("reply.commit", count),
                            Status.OK,
                            null,
                            0,
                            List.of());
        } catch (BatchEdits.Conflict e) {
            reply =
                    new Reply(
                            r.id(),
                            dim(l),
                            Messages.text("error.conflict", e.pos.toShortString()),
                            Status.CONFLICT,
                            null,
                            0,
                            List.of());
        } catch (RuntimeException e) {
            reply =
                    new Reply(
                            r.id(),
                            dim(l),
                            Messages.failure(e),
                            Status.REJECTED,
                            null,
                            0,
                            List.of());
        }
        return reply;
    }
}
