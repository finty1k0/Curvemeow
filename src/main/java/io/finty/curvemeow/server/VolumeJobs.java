package io.finty.curvemeow.server;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.BodyPartition;
import io.finty.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;

import java.util.*;
import java.util.concurrent.*;

/**
 * Large native requests send corners and the proposed patch. Reconstruct the read set on the server
 * and compare it with the client's preview before accepting the result.
 */
final class VolumeJobs {
    private static final Map<ServerLevel, Map<UUID, VolumeJobs>> jobs = new IdentityHashMap<>();
    private static final Map<ServerPlayer, UUID> last = new WeakHashMap<>();
    private final Wire.Request r;
    private final SelectionScan scan;
    private final String payload, stamp;
    private final boolean add;
    private final Map<BlockPos, BatchEdits.Snapshot> before = new LinkedHashMap<>();
    private CompletableFuture<Shape> result;
    private Iterator<V> targets;
    private UUID task;

    private record Shape(BodyPartition.Parts split, Map<V, Mesh> region) {}

    static void unload(ServerLevel level) {
        jobs.remove(level);
    }

    private VolumeJobs(Wire.Request r, Selection box) {
        this.r = r;
        scan = new SelectionScan(box);
        add = r.action() == Action.VOLUME_ADD;
        int end = r.text().indexOf(':');
        if (end < 0 && r.action() != Action.VOLUME_UNDO) throw new Problem("edit.targets");
        payload = r.text().substring(end + 1);
        stamp = end < 0 ? "" : r.text().substring(0, end);
    }

    static boolean accept(ServerPlayer p, Wire.Request r) {
        if (r.action() == Action.CANCEL_VOLUME) {
            var jobsHere = jobs.get(p.serverLevel());
            var active = jobsHere == null ? null : jobsHere.get(p.getUUID());
            if (active != null && active.r.id().equals(r.id())) {
                if (active.task != null) EditTasks.control(p, active.task, "cancel");
                else {
                    jobsHere.remove(p.getUUID());
                    if (active.result != null) active.result.cancel(false);
                    Wire.send(
                            p,
                            new Wire.Reply(
                                    r.id(),
                                    active.r.dimension(),
                                    Messages.text("edit.cancelled"),
                                    Wire.Status.REJECTED,
                                    null,
                                    0,
                                    List.of()));
                }
            }
            return true;
        }
        if (r.targets().size() != 2
                || !Set.of(Action.VOLUME_ADD, Action.VOLUME_CUT, Action.VOLUME_UNDO, Action.DECAL)
                        .contains(r.action())) return false;
        try {
            var box = new Selection(r.targets().get(0).pos(), r.targets().get(1).pos());
            if (box.small()) return false;
            if (!p.isCreative() || !WorldQueries.dim(p.serverLevel()).equals(r.dimension()))
                throw new Problem("edit.mode");
            var map = jobs.computeIfAbsent(p.serverLevel(), k -> new HashMap<>());
            if (map.containsKey(p.getUUID()) || EditTasks.busy(p) || r.id().equals(last.get(p)))
                throw new Problem("edit.changed");
            last.put(p, r.id());
            map.put(p.getUUID(), new VolumeJobs(r, box));
        } catch (RuntimeException ex) {
            reject(p, r, ex);
        }
        return true;
    }

    static void tick(ServerPlayer p) {
        var map = jobs.get(p.serverLevel());
        if (map == null) return;
        var j = map.get(p.getUUID());
        if (j == null) return;
        try {
            if (!p.isCreative() || !p.isAlive()) throw new Problem("edit.mode");
            if (j.task != null) {
                var info = EditTasks.control(p, j.task, "get");
                if (info.done()) {
                    boolean ok = info.state().equals("completed");
                    Wire.send(
                            p,
                            new Wire.Reply(
                                    j.r.id(),
                                    j.r.dimension(),
                                    ok
                                            ? (j.r.action() == Action.VOLUME_UNDO
                                                    ? Messages.text("reply.undo")
                                                    : Messages.text("reply.commit", info.changed()))
                                            : Component.literal(
                                                    info.error() == null
                                                            ? info.state()
                                                            : info.error()),
                                    ok ? Wire.Status.OK : Wire.Status.REJECTED,
                                    null,
                                    0,
                                    List.of()));
                    map.remove(p.getUUID());
                    return;
                }
                if (p.tickCount % 10 == 0) {
                    if (info.state().equals("paused")) EditTasks.control(p, j.task, "resume");
                    Wire.send(
                            p,
                            new Wire.Reply(
                                    j.r.id(),
                                    j.r.dimension(),
                                    Component.literal(
                                            "Curvemeow · "
                                                    + info.state()
                                                    + " "
                                                    + info.changed()
                                                    + "/"
                                                    + info.total()),
                                    Wire.Status.PROGRESS,
                                    null,
                                    0,
                                    List.of()));
                }
            } else j.step(p);
        } catch (RuntimeException e) {
            map.remove(p.getUUID());
            reject(p, j.r, e);
        }
    }

    private static void reject(ServerPlayer p, Wire.Request r, RuntimeException e) {
        Wire.send(
                p,
                new Wire.Reply(
                        r.id(),
                        r.dimension(),
                        Messages.failure(e),
                        Wire.Status.REJECTED,
                        null,
                        0,
                        List.of()));
    }

    private Shape compute() {
        if (r.action() == Action.DECAL) return new Shape(null, scan.meshes());
        var patch = VolumePatch.decode(payload);
        var choice =
                scan.box.choices(scan.body(), patch.faces(), add).stream()
                        .filter(c -> c.seed().equals(patch.seed()))
                        .findFirst()
                        .orElseThrow(() -> new Problem("history.seed"));
        V origin = Coordinates.v(scan.box.min());
        return new Shape(
                BodyPartition.indexed(choice.result(), origin),
                BodyPartition.indexed(choice.region(), origin).cells());
    }

    private void step(ServerPlayer p) {
        var l = p.serverLevel();
        var edits = EditHistory.selection(p);
        if (r.action() == Action.VOLUME_UNDO) {
            var tx = edits.peekUndo().orElseThrow(() -> new Problem("edit.undo"));
            if (!tx.changed().stream().allMatch(scan.box::contains))
                throw new Problem("edit.volume_undo");
            task = edits.submitReplay(p, false, tx.id(), i -> {});
            return;
        }
        long deadline = System.nanoTime() + 3000000;
        if (result == null) {
            if (!scan.advance(l, deadline)) return;
            if (!stamp.equals(scan.stamp()) || !scan.current(l))
                throw new Problem("edit.volume_stale");
            result = CompletableFuture.supplyAsync(this::compute);
            return;
        }
        if (!result.isDone()) return;
        var shape = result.join();
        if (targets == null) targets = shape.region.keySet().iterator();
        while (targets.hasNext()) {
            var pos = scan.box.min().offset(WorldQueries.pos(targets.next()));
            if (!scan.box.contains(pos)) throw new Problem("edit.outside_volume");
            var saved = BatchEdits.read(p, pos);
            if (saved.state().group() != null) throw new Problem("edit.volume_group");
            before.put(pos, saved);
            if (System.nanoTime() > deadline) return;
        }
        if (!scan.current(l)) throw new Problem("edit.volume_stale");
        var after =
                r.action() == Action.DECAL
                        ? DecalEdits.resolve(
                                new Wire.Request(
                                        r.id(), r.dimension(), r.action(), r.targets(), payload),
                                before)
                        : VolumeEdits.changes(
                                scan.box, add, shape.split, shape.region, before, scan.material());
        task =
                edits.submit(
                        p,
                        new BatchEdits.Plan(r.dimension(), p.getUUID(), before, after),
                        null,
                        i -> {});
    }
}
