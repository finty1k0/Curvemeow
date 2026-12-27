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
    private boolean ready;
    private RuntimeException error;
    private List<Face> pending;
    private boolean adding;
    private CompletableFuture<List<Preview>> future;
    private long checked = -1;
    private boolean fresh = true;

    VolumeDraft(BlockPos first, BlockPos second, Level level) {
        this.first = first.immutable();
        this.second = second.immutable();
        box = Selection.between(first, second);
        versions = box.small() ? box.versions(level) : List.of();
    }

    List<CellVersion> targets(Level level) {
        if (box.small()) return versions;
        if (!level.hasChunkAt(box.min()) || !level.hasChunkAt(box.max()))
            throw new Problem("edit.missing");
        return List.of(CellVersion.at(level, box.min()), CellVersion.at(level, box.max()));
    }

    String payload(String data) {
        if (box.small()) return data;
        requireScan();
        return scan.stamp() + ":" + data;
    }

    void tick(Level level) {
        if (scan == null || ready) return;
        if (error instanceof Problem p && p.key().equals("edit.missing")) error = null;
        if (error != null) return;
        try {
            ready = scan.advance(level, System.nanoTime() + 2000000L);
        } catch (RuntimeException e) {
            error = e;
        }
    }

    void close() {
        if (future != null) future.cancel(false);
    }

    int scanned() {
        return scan == null ? 0 : scan.count();
    }

    boolean waiting() {
        return scan != null && error == null && (!ready || future != null && !future.isDone());
    }

    boolean current(Level level) {
        if (!box.small()) {
            if (scan == null) return true;
            if (level.getGameTime() != checked) {
                checked = level.getGameTime();
                fresh = scan.current(level);
            }
            return fresh;
        }
        for (var t : versions)
            if (!level.hasChunkAt(t.pos()) || !CellVersion.at(level, t.pos()).equals(t))
                return false;
        return true;
    }

    private void requireScan() {
        if (scan == null) scan = new SelectionScan(box);
        if (error != null) throw error;
        if (!ready) throw new Problem("hud.wait");
    }

    Map<V, Form> forms(Level level) {
        var forms = new LinkedHashMap<V, Form>();
        if (!box.small()) {
            requireScan();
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
        if (box.small()) {
            if (base == null) base = box.read(level);
            return solve(base, faces, add, versions);
        }
        requireScan();
        if (future == null || !faces.equals(pending) || adding != add) {
            if (future != null && !future.isDone()) throw new Problem("hud.wait");
            var fixed = List.copyOf(faces);
            pending = fixed;
            adding = add;
            var corners = targets(level);
            future = CompletableFuture.supplyAsync(() -> solve(scan.body(), fixed, add, corners));
        }
        if (!future.isDone()) throw new Problem("hud.wait");
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            throw new Problem("geometry.partition");
        }
    }

    private List<Preview> solve(Body body, List<Face> faces, boolean add, List<CellVersion> read) {
        var options = box.choices(body, faces, add);
        var out = new ArrayList<Preview>();
        for (var choice : options) {
            var region = new LinkedHashMap<BlockPos, Mesh>();
            BodyPartition.indexed(choice.region(), Coordinates.v(box.min()))
                    .cells()
                    .forEach((v, mesh) -> region.put(box.min().offset(WorldQueries.pos(v)), mesh));
            var patch = new VolumePatch(faces, choice.seed());
            out.add(
                    new Preview(
                            add ? Action.VOLUME_ADD : Action.VOLUME_CUT,
                            payload(patch.encode()),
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
        return List.copyOf(out);
    }
}
