package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.SurfaceGrid;
import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.forge.CellVersion;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.modeling.BodyPartition;
import io.fin1k0.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.*;

/** Keep the complete read set fixed from box selection through the next server reply. */
final class VolumeDraft {
    final Selection box;
    final BlockPos first, second;
    final List<CellVersion> versions;
    private final Map<BlockPos, SurfaceGrid> grids = new HashMap<>();
    private Body base;

    VolumeDraft(BlockPos first, BlockPos second, Level level) {
        this.first = first.immutable();
        this.second = second.immutable();
        box = Selection.between(first, second);
        versions = box.versions(level);
    }

    void load(Level level) {
        if (base == null) base = box.read(level);
    }

    boolean current(Level level) {
        for (var t : versions) if (!CellVersion.at(level, t.pos()).equals(t)) return false;
        return true;
    }

    List<Mesh.Edge> grid(BlockPos p, Mesh mesh, int divisions) {
        return grids.computeIfAbsent(p, k -> new SurfaceGrid()).lines(mesh, divisions);
    }

    List<Preview> previews(Level level, List<Face> faces, boolean add) {
        if (!current(level)) throw new Problem("edit.volume_stale");
        load(level);
        var options = box.choices(base, faces, add);
        var out = new ArrayList<Preview>();
        for (var choice : options) {
            var region = new LinkedHashMap<BlockPos, Mesh>();
            BodyPartition.split(choice.region())
                    .forEach((v, mesh) -> region.put(box.min().offset(WorldQueries.pos(v)), mesh));
            var patch = new VolumePatch(faces, choice.seed());
            out.add(
                    new Preview(
                            add ? Action.VOLUME_ADD : Action.VOLUME_CUT,
                            patch.encode(),
                            versions,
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
