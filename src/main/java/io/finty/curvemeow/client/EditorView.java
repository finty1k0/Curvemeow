package io.finty.curvemeow.client;

import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.geometry.Face;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.item.ToolKind;

import net.minecraft.core.BlockPos;

import java.util.List;

/** Read-only input for the HUD and world overlay. No live session or mutable draft escapes. */
record EditorView(
        PathDraft.View path,
        BlockPos firstCorner,
        BlockPos target,
        BlockPos hover,
        Box volume,
        ToolKind tool,
        Sketch draft,
        DecalDraft.View paint,
        Preview preview,
        boolean awaitingConfirmation,
        boolean live,
        boolean manual,
        boolean throughSurface,
        boolean pending,
        boolean resizing) {
    record Box(
            BlockPos first,
            BlockPos second,
            io.finty.curvemeow.forge.Selection selection,
            List<CellVersion> versions,
            long sections,
            int scanned,
            boolean waiting) {}

    record Sketch(
            int grid,
            int corners,
            boolean curved,
            boolean adding,
            V extent,
            V cursor,
            List<V> axes,
            List<V> points,
            List<Face> faces,
            Face active) {
        static Sketch of(Draft d) {
            return new Sketch(
                    d.grid(),
                    d.corners(),
                    d.curved(),
                    d.adding(),
                    d.extent(),
                    d.cursor(),
                    d.axes(),
                    List.copyOf(d.points()),
                    List.copyOf(d.faces()),
                    d.active());
        }
    }

    static EditorView capture(EditSession s, RegionFocus focus) {
        var volume = s.volume();
        var tool = s.mc.player == null ? null : ToolKind.of(s.mc.player.getMainHandItem());
        return new EditorView(
                PathDraft.current(s),
                s.firstCorner(),
                s.target(),
                s.hover(),
                volume == null
                        ? null
                        : new Box(
                                volume.first,
                                volume.second,
                                volume.box,
                                volume.versions,
                                volume.box.sections().count(),
                                volume.scanned(),
                                volume.waiting()),
                tool,
                Sketch.of(s.draft),
                s.paint == null ? null : s.paint.view(),
                s.preview() != null ? s.preview() : focus.shown(),
                s.preview() != null,
                focus.shown() != null && (s.preview() == null || s.preview() == focus.shown()),
                focus.manual(),
                focus.throughSurface(),
                s.pending() != null,
                tool == ToolKind.SELECT && !s.hasWork() && s.mc.options.keyShift.isDown());
    }
}
