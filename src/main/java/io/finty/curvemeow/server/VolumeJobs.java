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
    private SelectionScan scan;
    private final FutureTask<Selection> preparing;
    private final boolean remote;
    private static final ExecutorService paths =
            Executors.newSingleThreadExecutor(
                    r -> {
                        var t = new Thread(r, "Curvemeow path masks");
                        t.setDaemon(true);
                        return t;
                    });
    private final String payload, stamp;
    private final boolean add;
    private final Map<BlockPos, BatchEdits.Snapshot> before = new LinkedHashMap<>();
    private CompletableFuture<Shape> result;
    private Iterator<BlockPos> targets;
    private BlockPos next;
    private final ChunkWindow window = new ChunkWindow();
    private Cells.Watch watch;
    private UUID task;

    private record Shape(
            BodyPartition.Parts split, Map<V, Mesh> region, List<BlockPos> positions) {}

    private Shape ordered(BodyPartition.Parts split, Map<V, Mesh> region) {
        var positions =
                region.keySet().stream()
                        .map(v -> scan.box.min().offset(WorldQueries.pos(v)))
                        .sorted(
                                Comparator.comparingLong(
                                                (BlockPos pos) ->
                                                        net.minecraft.world.level.ChunkPos.asLong(
                                                                pos))
                                        .thenComparing(BlockPos::compareTo))
                        .toList();
        return new Shape(split, region, positions);
    }

    static void unload(ServerLevel level) {
        var map = jobs.remove(level);
        if (map != null) map.values().forEach(VolumeJobs::close);
    }

    static void leave(ServerPlayer player) {
        for (var map : jobs.values()) {
            var job = map.remove(player.getUUID());
            if (job != null) job.close();
        }
    }

    private void close() {
        window.close();
        if (preparing != null) preparing.cancel(true);
        if (watch != null) watch.close();
        if (result != null && !result.isDone()) result.cancel(false);
    }

    private VolumeJobs(Wire.Request r, Selection box) {
        this.r = r;
        add = r.action() == Action.VOLUME_ADD;
        var text = r.text();
        String path = null;
        if (text.startsWith("P!")) {
            int separator = text.indexOf('!', 2);
            if (separator < 0) throw new Problem("path.invalid");
            path = text.substring(2, separator);
            text = text.substring(separator + 1);
        }
        boolean reading = r.action() == Action.SCAN_VOLUME;
        int end = text.indexOf(':');
        if (end < 0 && !reading && r.action() != Action.VOLUME_UNDO)
            throw new Problem("edit.targets");
        payload = text.substring(end + 1);
        stamp = end < 0 ? "" : text.substring(0, end);
        remote = reading || stamp.startsWith("r");
        if (path == null) {
            preparing = null;
            scan = new SelectionScan(box, remote);
        } else {
            var encoded = path;
            preparing =
                    new FutureTask<>(
                            () -> {
                                var selected = Selection.path(PathCodec.decode(encoded));
                                if (!selected.min().equals(box.min())
                                        || !selected.max().equals(box.max()))
                                    throw new Problem("path.invalid");
                                return selected;
                            });
            paths.execute(preparing);
        }
    }

    private boolean prepared() {
        if (scan != null) return true;
        if (!preparing.isDone()) return false;
        try {
            scan = new SelectionScan(preparing.get(), remote);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Problem("edit.cancelled");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException error) throw error;
            throw new Problem("path.invalid");
        }
    }

    private boolean acquire(ServerPlayer player, SectionIndex.Part part) {
        if (!window.acquire(player, part.first())) return false;
        if (scan.box.path() != null) {
            for (int i = 0; i < part.size(); i++) {
                var p = part.at(i);
                if (part.contains(p.getX(), p.getY(), p.getZ())
                        && !player.serverLevel().mayInteract(player, p))
                    throw new Problem("edit.access");
            }
        }
        return true;
    }

    static boolean accept(ServerPlayer p, Wire.Request r) {
        if (r.action() == Action.CANCEL_VOLUME) {
            var jobsHere = jobs.get(p.serverLevel());
            var active = jobsHere == null ? null : jobsHere.get(p.getUUID());
            if (active != null && active.r.id().equals(r.id())) {
                if (active.task != null) EditTasks.control(p, active.task, "cancel");
                else {
                    jobsHere.remove(p.getUUID());
                    active.close();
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
                || !Set.of(
                                Action.VOLUME_ADD,
                                Action.VOLUME_CUT,
                                Action.VOLUME_UNDO,
                                Action.DECAL,
                                Action.SCAN_VOLUME)
                        .contains(r.action())) return false;
        try {
            var box = new Selection(r.targets().get(0).pos(), r.targets().get(1).pos());
            if (box.small()
                    && r.action() != Action.SCAN_VOLUME
                    && !r.text().startsWith("r")
                    && !r.text().startsWith("P!")) return false;
            if (!p.isCreative() || !WorldQueries.dim(p.serverLevel()).equals(r.dimension()))
                throw new Problem("edit.mode");
            if (r.action() == Action.SCAN_VOLUME && !ServerConfig.remote(p))
                throw new Problem("edit.remote_disabled");
            var level = p.serverLevel();
            for (var corner : List.of(box.min(), box.max())) {
                if (!level.isInWorldBounds(corner)
                        || !level.getWorldBorder().isWithinBounds(corner))
                    throw new Problem("edit.bounds");
                if (!r.text().startsWith("P!") && !level.mayInteract(p, corner))
                    throw new Problem("edit.access");
            }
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
            if (!j.prepared()) return;
            if (j.r.action() == Action.SCAN_VOLUME) {
                if (j.preview(p)) {
                    j.close();
                    map.remove(p.getUUID());
                }
                return;
            }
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
                    j.close();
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
            } else {
                j.step(p);
                if (j.task == null && p.tickCount % 10 == 0)
                    Wire.send(
                            p,
                            new Wire.Reply(
                                    j.r.id(),
                                    j.r.dimension(),
                                    Messages.text(
                                            "hud.scanning",
                                            j.scan.count(),
                                            j.scan.box.sections().count()),
                                    Wire.Status.PROGRESS,
                                    null,
                                    0,
                                    List.of()));
            }
        } catch (RuntimeException e) {
            j.close();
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
                        e instanceof Problem failure && failure.key().equals("edit.volume_stale")
                                ? Wire.Status.CONFLICT
                                : Wire.Status.REJECTED,
                        null,
                        0,
                        List.of()));
    }

    private boolean preview(ServerPlayer player) {
        if (!ServerConfig.remote(player)) throw new Problem("edit.remote_disabled");
        var level = player.serverLevel();
        if (watch == null) watch = Cells.of(level).watch(scan.box);
        if (watch.stale()) throw new Problem("edit.volume_stale");
        var output = new VolumePages(player, r);
        boolean done =
                scan.advance(
                        level, System.nanoTime() + 3000000L, part -> acquire(player, part), output);
        if (watch.stale() || done && !scan.current(level)) throw new Problem("edit.volume_stale");
        output.flush(done ? scan.stamp() : "");
        if (!done && player.tickCount % 20 == 0)
            Wire.send(
                    player,
                    new Wire.Reply(
                            r.id(),
                            r.dimension(),
                            Messages.text(
                                    "hud.scanning", scan.count(), scan.box.sections().count()),
                            Wire.Status.PROGRESS,
                            null,
                            0,
                            List.of()));
        return done;
    }

    private Shape compute() {
        if (r.action() == Action.DECAL) return ordered(null, scan.meshes());
        var patch = VolumePatch.decode(payload);
        var choice =
                scan.box.choices(scan.body(), patch.faces(), add).stream()
                        .filter(c -> c.seed().equals(patch.seed()))
                        .findFirst()
                        .orElseThrow(() -> new Problem("history.seed"));
        V origin = Coordinates.v(scan.box.min());
        return ordered(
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
        if (watch == null) watch = Cells.of(l).watch(scan.box);
        if (watch.stale()) throw new Problem("edit.volume_stale");
        if (result == null) {
            if (!scan.advance(l, deadline, part -> acquire(p, part))) return;
            window.close();
            if (!stamp.equals(scan.stamp()) || !scan.current(l))
                throw new Problem("edit.volume_stale");
            result = CompletableFuture.supplyAsync(this::compute);
            return;
        }
        if (!result.isDone()) return;
        var shape = result.join();
        if (targets == null) targets = shape.positions.iterator();
        while (next != null || targets.hasNext()) {
            if (next == null) next = targets.next();
            var pos = next;
            if (!scan.box.contains(pos)) throw new Problem("edit.outside_volume");
            if (!window.acquire(p, pos)) return;
            var saved = BatchEdits.read(p, pos);
            next = null;
            if (saved.state().group() != null) throw new Problem("edit.volume_group");
            before.put(pos, saved);
            if (System.nanoTime() > deadline) return;
        }
        window.close();
        if (watch.stale() || !scan.current(l)) throw new Problem("edit.volume_stale");
        watch.close();
        var after =
                r.action() == Action.DECAL
                        ? DecalEdits.resolve(
                                new Wire.Request(
                                        r.id(), r.dimension(), r.action(), r.targets(), payload),
                                before)
                        : VolumeEdits.changes(
                                scan.box, add, shape.split, shape.region, before, scan.material());
        if (!after.keySet().stream().allMatch(scan.box::contains))
            throw new Problem("edit.outside_volume");
        task =
                edits.submit(
                        p,
                        new BatchEdits.Plan(r.dimension(), p.getUUID(), before, after),
                        null,
                        i -> {});
    }
}
