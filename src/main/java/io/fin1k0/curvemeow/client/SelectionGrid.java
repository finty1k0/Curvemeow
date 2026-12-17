package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.editor.SurfaceGrid;
import io.fin1k0.curvemeow.forge.CellVersion;
import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.Mesh;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.*;

/** Reuse grid lines per selected cell until the mesh or the resolution changes. */
final class SelectionGrid {
    record Cell(BlockPos pos, List<Mesh.Edge> lines, List<Mesh.Edge> outline) {}

    private final SurfaceGrid single = new SurfaceGrid();
    private final Map<BlockPos, SurfaceGrid> grids = new HashMap<>();
    private List<CellVersion> selection;

    void clear() {
        grids.clear();
        selection = null;
    }

    List<Cell> cells(Level level, EditorView view) {
        var volume = view.volume();
        if (selection != null && (volume == null || selection != volume.versions())) clear();
        if (view.target() == null || view.preview() != null || !ClientConfig.GRID_VISIBLE.get())
            return List.of();
        int divisions = view.draft().grid();
        if (volume == null) {
            var mesh = WorldQueries.current(level, view.target()).shape().mesh();
            return List.of(new Cell(view.target(), single.lines(mesh, divisions), List.of()));
        }
        selection = volume.versions();
        List<Cell> cells = new ArrayList<>();
        for (var version : selection) {
            var pos = version.pos();
            if (level.getBlockState(pos).isAir()) continue;
            var mesh = WorldQueries.current(level, pos).shape().mesh();
            var grid = grids.computeIfAbsent(pos, key -> new SurfaceGrid());
            cells.add(new Cell(pos, grid.lines(mesh, divisions), Outline.features(mesh)));
        }
        return cells;
    }
}
