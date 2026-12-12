package io.fin1k0.curvemeow.server;

import static io.fin1k0.curvemeow.forge.WorldQueries.*;
import static io.fin1k0.curvemeow.sync.Wire.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.TemplateData;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.AABB;

import java.util.*;

public final class Edits {
    private static final Map<ServerPlayer, UndoHistory> history = new WeakHashMap<>();
    private static final Map<ServerPlayer, Map<UUID, Reply>> seen = new WeakHashMap<>();

    private static final class VersionConflict extends RuntimeException {
        final BlockPos pos;

        VersionConflict(BlockPos pos) {
            this.pos = pos;
        }
    }

    private static void check(boolean ok, String message, Object... args) {
        if (!ok) throw new Problem(message, args);
    }

    private static void verify(ServerPlayer player, Target t) {
        ServerLevel l = player.serverLevel();
        BlockPos p = t.pos();
        check(
                l.hasChunkAt(p) && l.isInWorldBounds(p) && l.getWorldBorder().isWithinBounds(p),
                "edit.bounds");
        if (t.epoch() == 0 || !Target.at(l, p).equals(t)) throw new VersionConflict(p);
        check(Cells.allowed(l.getBlockState(p).getBlock()), "edit.material", p.toShortString());
        check(
                l.mayInteract(player, p)
                        && player.distanceToSqr(p.getX() + .5, p.getY() + .5, p.getZ() + .5) < 144,
                "edit.access");
    }

    public static void handle(ServerPlayer player, Request r) {
        Wire.send(player, evaluate(player, r));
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
            UndoHistory undo = history.computeIfAbsent(player, k -> new UndoHistory());
            boolean back = r.action() == Action.UNDO;
            if (r.action() == Action.UNKNOWN) throw new Problem("edit.unknown");
            var last = back ? undo.latest(l) : null;
            List<Target> versions = back ? last.versions() : r.targets();
            Set<BlockPos> expected = new HashSet<>();
            for (Target t : versions) {
                verify(player, t);
                check(expected.add(t.pos()), "edit.duplicate");
            }
            Map<BlockPos, Design> changes;
            if (r.action() == Action.SAVE_TEMPLATE || r.action() == Action.APPLY_TEMPLATE) {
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
            } else changes = back ? last.previous() : EditOperations.resolve(l, r);
            check(changes.keySet().equals(expected), "edit.changed");
            Map<BlockPos, Design> previous = new LinkedHashMap<>();
            Map<BlockPos, Cells.Cell> ready = new LinkedHashMap<>();
            int bytes = 0;
            for (var entry : changes.entrySet()) {
                BlockPos p = entry.getKey();
                Design d = entry.getValue();
                bytes += Mpd.template(d, !d.history().isEmpty()).length();
                check(bytes <= 8 << 20, "edit.limit");
                var hull = Cells.hull(d.shape().mesh());
                for (var entity :
                        l.getEntities(
                                (net.minecraft.world.entity.Entity) null,
                                new AABB(p),
                                e -> e.isAlive() && !e.isSpectator() && !e.noPhysics)) {
                    check(
                            !hull.overlaps(
                                    Cells.box(entity.getBoundingBox()).move(Cells.v(p).mul(-1))),
                            "edit.overlap");
                }
                var old = Cells.of(l).at(p);
                previous.put(p, old == null ? Design.CUBE : old.design());
                ready.put(
                        p,
                        d.equals(Design.CUBE)
                                ? null
                                : new Cells.Cell(
                                        l.getBlockState(p).getBlock(),
                                        d,
                                        Cells.of(l).revision(p) + 1));
            }
            WorldSync.publish(l, ready);
            undo.committed(l, back, versions, previous);
            reply =
                    new Reply(
                            r.id(),
                            dim(l),
                            back
                                    ? Messages.text("reply.undo")
                                    : Messages.text("reply.commit", ready.size()),
                            Status.OK,
                            null,
                            0,
                            List.of());
        } catch (VersionConflict e) {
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
