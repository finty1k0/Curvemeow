package io.fin1k0.curvemeow.sync;

import static io.fin1k0.curvemeow.sync.Wire.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.forge.WorldStorage;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow")
public final class Edits {
    private record Undo(
            String dimension,
            List<Target> versions,
            List<Target> before,
            Map<BlockPos, Design> previous) {}

    private static final Map<ServerPlayer, Deque<Undo>> undo = new WeakHashMap<>();
    private static final Map<ServerPlayer, Map<UUID, Reply>> seen = new WeakHashMap<>();

    public static String dim(Level l) {
        return l.dimension().location().toString();
    }

    public static Target target(Level l, BlockPos p) {
        Cells cells = Cells.of(l);
        return new Target(
                p.immutable(),
                cells.epoch(ChunkPos.asLong(p)),
                cells.revision(p),
                BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).toString());
    }

    private static Update update(ServerLevel l, BlockPos p) {
        var c = Cells.of(l).at(p);
        return new Update(
                target(l, p),
                c == null ? "" : Mpd.template(c.design(), !c.design().history().isEmpty()));
    }

    @SubscribeEvent
    public static void watch(ChunkWatchEvent.Watch event) {
        var l = event.getLevel();
        var cells = Cells.of(l);
        long key = event.getPos().toLong();
        if (cells.epoch(key) == 0) WorldStorage.loadChunk(l, event.getChunk());
        List<Update> updates = cells.positions(key).stream().map(p -> update(l, p)).toList();
        Wire.send(
                event.getPlayer(),
                new Reply(
                        PUSH,
                        dim(l),
                        Component.empty(),
                        Status.OK,
                        key,
                        cells.epoch(key),
                        updates));
    }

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
        if (t.epoch() == 0 || !target(l, p).equals(t)) throw new VersionConflict(p);
        check(Cells.allowed(l.getBlockState(p).getBlock()), "edit.material", p.toShortString());
        check(
                l.mayInteract(player, p)
                        && player.distanceToSqr(p.getX() + .5, p.getY() + .5, p.getZ() + .5) < 144,
                "edit.access");
    }

    public static Design current(Level l, BlockPos p) {
        var cell = Cells.get(l, p);
        return cell == null ? Design.CUBE : cell.design();
    }

    private static Map<BlockPos, Design> resolve(ServerLevel l, Request r) {
        Map<BlockPos, Design> changes = new LinkedHashMap<>();
        BlockPos p = r.targets().get(0).pos();
        switch (r.action()) {
            case "apply" -> changes.put(p, Mpd.read(r.text()).apply(current(l, p)));
            case "reset" -> changes.put(p, Design.CUBE);
            case "cutPositive", "cutNegative", "batchAdd" -> {
                var item = Mpd.read(r.text()).design().shape().parts().get(0);
                BlockPos anchor = p.subtract(pos(item.delta()));
                var pieces = Fragments.split(item.face());
                boolean add = r.action().equals("batchAdd");
                Set<BlockPos> supplied = new HashSet<>();
                r.targets().forEach(t -> supplied.add(t.pos()));
                pieces.forEach(
                        (offset, patch) -> {
                            var q = anchor.offset(pos(offset));
                            check(supplied.contains(q), "edit.targets");
                            var before = current(l, q);
                            var choice =
                                    BatchCut.choose(
                                            before, patch, add, r.action().equals("cutPositive"));
                            var steps = new ArrayList<>(before.history());
                            steps.add(new Design.Step(add, patch, choice.seed()));
                            changes.put(q, new Design(choice.result(), steps));
                        });
            }
            case "split", "rebuild" -> {
                var part = Mpd.read(r.text()).design().shape().parts().get(0);
                if (r.action().equals("rebuild")) {
                    var old = current(l, p).shape().parts().get(0);
                    BlockPos anchor = p.subtract(pos(old.delta()));
                    Map<V, Form> group = new HashMap<>();
                    for (V d : Fragments.split(old.face()).keySet()) {
                        BlockPos q = anchor.offset(pos(d));
                        check(l.hasChunkAt(q), "edit.missing");
                        group.put(d, current(l, q).shape());
                        changes.put(q, Design.CUBE);
                    }
                    Fragments.join(group);
                }
                BlockPos anchor = p.subtract(pos(part.delta()));
                Fragments.split(part.face())
                        .forEach(
                                (d, f) ->
                                        changes.put(
                                                anchor.offset(pos(d)), new Design(f, List.of())));
            }
            default -> throw new Problem("edit.unknown");
        }
        return changes;
    }

    public static BlockPos pos(V v) {
        return new BlockPos((int) v.x(), (int) v.y(), (int) v.z());
    }

    static void handle(ServerPlayer player, Request r) {
        Wire.send(player, evaluate(player, r));
    }

    static Reply evaluate(ServerPlayer player, Request r) {
        ServerLevel l = player.serverLevel();
        Map<UUID, Reply> recent = seen.computeIfAbsent(player, k -> new LinkedHashMap<>());
        if (recent.containsKey(r.id())) return recent.get(r.id());
        Reply reply;
        try {
            check(player.isCreative() && dim(l).equals(r.dimension()), "edit.mode");
            Deque<Undo> stack = undo.computeIfAbsent(player, k -> new ArrayDeque<>());
            boolean back = r.action().equals("undo");
            if (back) check(!stack.isEmpty() && stack.peek().dimension.equals(dim(l)), "edit.undo");
            List<Target> versions = back ? stack.peek().versions : r.targets();
            Set<BlockPos> expected = new HashSet<>();
            for (Target t : versions) {
                verify(player, t);
                check(expected.add(t.pos()), "edit.duplicate");
            }
            Map<BlockPos, Design> changes = back ? stack.peek().previous : resolve(l, r);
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
            publish(l, ready);
            if (back) {
                // Only rebase predecessors that still reference the exact version just restored.
                var restored = stack.pop();
                Map<Target, Target> rewrite = new HashMap<>();
                for (Target old : restored.before()) rewrite.put(old, target(l, old.pos()));
                var rebased = new ArrayDeque<Undo>();
                for (var earlier : stack) {
                    var valid =
                            earlier.dimension.equals(dim(l))
                                    ? earlier.versions.stream()
                                            .map(t -> rewrite.getOrDefault(t, t))
                                            .toList()
                                    : earlier.versions;
                    rebased.add(
                            new Undo(earlier.dimension, valid, earlier.before, earlier.previous));
                }
                stack.clear();
                stack.addAll(rebased);
            } else {
                stack.push(
                        new Undo(
                                dim(l),
                                changes.keySet().stream().map(p -> target(l, p)).toList(),
                                versions,
                                previous));
                if (stack.size() > 32) stack.removeLast();
            }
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
        recent.put(r.id(), reply);
        if (recent.size() > 64) recent.remove(recent.keySet().iterator().next());
        return reply;
    }

    public static void publish(ServerLevel l, Map<BlockPos, Cells.Cell> changes) {
        var cells = Cells.of(l);
        WorldStorage.changed(l, changes);
        changes.forEach((p, c) -> cells.update(p, c, cells.revision(p) + 1));
        Map<ServerPlayer, List<Update>> batches = new HashMap<>();
        for (var p : changes.keySet()) {
            var u = update(l, p);
            l.getChunkSource().getLightEngine().checkBlock(p);
            for (var player : l.getChunkSource().chunkMap.getPlayers(new ChunkPos(p), false))
                batches.computeIfAbsent(player, k -> new ArrayList<>()).add(u);
        }
        batches.forEach(
                (player, list) ->
                        Wire.send(
                                player,
                                new Reply(
                                        PUSH,
                                        dim(l),
                                        Component.empty(),
                                        Status.OK,
                                        null,
                                        0,
                                        list)));
    }
}
