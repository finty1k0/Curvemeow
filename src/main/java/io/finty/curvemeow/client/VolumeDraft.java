package io.finty.curvemeow.client;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.BodyPartition;
import io.finty.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.*;
import java.util.concurrent.*;

/**
 * The original small path is synchronous. Large drafts capture sections on demand and only send
 * corners, a read-set stamp and the user's proposal to the authoritative server.
 */
final class VolumeDraft {
    final Selection box;
    final BlockPos first, second;
    final List<CellVersion> versions;
    private Body base;
    private SelectionScan scan;
    private RemoteVolume remote;
    private boolean ready;
    private RuntimeException error;
    private List<Face> pending;
    private boolean adding;
    private CompletableFuture<List<Preview>> future;
    private long checked = -1;
    private boolean fresh = true;
    private boolean dropped;

    // ClientLevel.hasChunk always returns true, including outside the render distance.
    static boolean present(Level level, BlockPos p) {
        return level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) != null
                && Cells.of(level).epoch(net.minecraft.world.level.ChunkPos.asLong(p)) != 0;
    }

    void unload(net.minecraft.world.level.ChunkPos at) {
        if (remote != null || versions.isEmpty() && scan == null) return;
        if (box.sections().hasColumn(at)) dropped = true;
    }

    VolumeDraft(BlockPos first, BlockPos second, Level level) {
        this.first = first.immutable();
        this.second = second.immutable();
        box = Selection.between(first, second);
        versions =
                box.small() && box.positions().stream().allMatch(pos -> present(level, pos))
                        ? box.versions(level)
                        : List.of();
    }

    VolumeDraft(Selection selection, Level level) {
        box = selection;
        first = selection.min();
        second = selection.max();
        versions = List.of();
    }

    VolumeDraft fresh(Level level) {
        return box.path() == null
                ? new VolumeDraft(first, second, level)
                : new VolumeDraft(box, level);
    }

    boolean incremental() {
        return versions.isEmpty() || remote != null;
    }

    List<CellVersion> targets(Level level) {
        if (!incremental()) return versions;
        // Two positions describe the selection. The server obtains and checks every actual state.
        return List.of(corner(box.min()), corner(box.max()));
    }

    private CellVersion corner(BlockPos pos) {
        return new CellVersion(pos, 0, 0, "minecraft:air");
    }

    String payload(String data) {
        if (!incremental()) return data;
        requireScan();
        return PathCodec.wrap(
                box.path(), (remote != null ? remote.stamp() : scan.stamp()) + ":" + data);
    }

    RemoteVolume remote() {
        return remote;
    }

    /** Switch to a server snapshot if a loaded preview loses any of its columns. */
    boolean tick(Level level) {
        if (remote != null) {
            remote.tick(level);
            return false;
        }
        if (dropped) {
            request(level);
            return true;
        }
        if (scan == null || ready || error != null) return false;
        try {
            ready = scan.advance(level, System.nanoTime() + 2000000L);
        } catch (Problem e) {
            if (e.key().equals("edit.missing")) {
                request(level);
                return true;
            }
            error = e;
        } catch (RuntimeException e) {
            error = e;
        }
        return false;
    }

    private void request(Level level) {
        if (future != null) future.cancel(false);
        future = null;
        scan = null;
        remote = new RemoteVolume(level, box, List.of(corner(box.min()), corner(box.max())));
    }

    void close() {
        if (remote != null) remote.cancel();
        if (future != null) future.cancel(false);
    }

    int scanned() {
        return remote != null ? remote.count() : scan == null ? 0 : scan.count();
    }

    boolean waiting() {
        return (remote != null ? remote.pending() : scan != null && error == null && !ready)
                || future != null && !future.isDone();
    }

    boolean current(Level level) {
        if (incremental()) {
            if (scan == null) return true;
            if (level.getGameTime() != checked) {
                checked = level.getGameTime();
                fresh = scan.current(level);
            }
            return fresh;
        }
        for (var t : versions)
            if (!present(level, t.pos()) || !CellVersion.at(level, t.pos()).equals(t)) return false;
        return true;
    }

    void startScan() {
        if (incremental() && scan == null && remote == null) scan = new SelectionScan(box);
    }

    void requireScan() {
        if (!incremental()) return;
        if (remote != null) {
            remote.stamp();
            return;
        }
        startScan();
        if (error != null) throw error;
        if (!ready) throw new Problem("hud.wait");
    }

    Map<V, Form> forms(Level level) {
        var forms = new LinkedHashMap<V, Form>();
        if (incremental()) {
            requireScan();
            if (remote != null) return remote.forms();
            scan.meshes().forEach((p, m) -> forms.put(p, new Form(m)));
        } else
            for (var p : box.positions())
                if (!level.getBlockState(p).isAir())
                    forms.put(
                            Coordinates.v(p.subtract(box.min())),
                            WorldQueries.current(level, p).shape());
        return forms;
    }

    List<Preview> previews(Level level, List<Face> faces, boolean add) {
        if (!current(level)) throw new Problem("edit.volume_stale");
        if (!incremental()) {
            if (base == null) base = box.read(level);
            return solve(base, faces, add, versions, "");
        }
        requireScan();
        if (future == null || !faces.equals(pending) || adding != add) {
            if (future != null && !future.isDone()) throw new Problem("hud.wait");
            var fixed = List.copyOf(faces);
            pending = fixed;
            adding = add;
            var corners = targets(level);
            var source = scan;
            var snapshot = remote;
            String prefix = payload("");
            future =
                    CompletableFuture.supplyAsync(
                            () ->
                                    solve(
                                            snapshot == null ? source.body() : snapshot.body(),
                                            fixed,
                                            add,
                                            corners,
                                            prefix));
        }
        if (!future.isDone()) throw new Problem("hud.wait");
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            throw new Problem("geometry.partition");
        }
    }

    private List<Preview> solve(
            Body body, List<Face> faces, boolean add, List<CellVersion> read, String prefix) {
        var options = box.choices(body, faces, add);
        var out = new ArrayList<Preview>();
        for (var choice : options) {
            var region = new LinkedHashMap<BlockPos, Mesh>();
            BodyPartition.indexed(choice.region(), Coordinates.v(box.min()))
                    .cells()
                    .forEach((v, mesh) -> region.put(box.min().offset(WorldQueries.pos(v)), mesh));
            if (box.path() != null && !region.keySet().stream().allMatch(box::contains)) continue;
            var patch = new VolumePatch(faces, choice.seed());
            out.add(
                    new Preview(
                            add ? Action.VOLUME_ADD : Action.VOLUME_CUT,
                            prefix + patch.encode(),
                            read,
                            region,
                            !add,
                            Messages.text(
                                    "preview.volume",
                                    Messages.text(add ? "preview.add" : "preview.cut"),
                                    out.size() + 1,
                                    options.size(),
                                    region.size(),
                                    String.format(Locale.ROOT, "%.4f", choice.region().volume()))));
        }
        if (out.isEmpty() && box.path() != null) throw new Problem("edit.outside_volume");
        return List.copyOf(out);
    }
}
