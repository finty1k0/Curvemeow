package io.finty.curvemeow.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.finty.curvemeow.editor.PathLines;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.geometry.*;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.util.List;

final class EditorOverlay {
    private static final int GRID_COLOR = 0x80e0e0e0;

    static void render(RenderLevelStageEvent e, EditorView view, List<SelectionGrid.Cell> cells) {
        var draft = view.draft();
        var preview = view.preview();
        boolean live = view.live();
        var base = view.firstCorner() != null ? view.firstCorner() : view.target();
        if (base == null && view.path() == null) return;
        V eye = Coordinates.v(e.getCamera().getPosition()),
                offset = base == null ? V.ZERO : Coordinates.v(base).minus(eye);
        BufferBuilder out = Tesselator.getInstance().getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var pose = e.getPoseStack().last();
            if (view.path() != null) {
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                path(view.path(), eye, pose, out);
                draw(out);
                if (view.volume() == null) return;
            }
            if (view.firstCorner() != null) {
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                if (view.hover() != null && !view.hover().equals(base)) {
                    V other = Coordinates.v(view.hover()).minus(eye);
                    previewBox(pose, out, offset, other);
                    box(pose, out, other, V.ONE, 0xeaffcc63);
                }
                box(pose, out, offset, V.ONE, 0xf076beff);
                draw(out);
                return;
            }
            if (!cells.isEmpty()) {
                RenderSystem.enableDepthTest();
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                for (var cell : cells) {
                    V origin = Coordinates.v(cell.pos()).minus(eye);
                    grid(pose, out, origin, cell.lines());
                    for (var edge : cell.outline())
                        line(
                                pose,
                                out,
                                origin.plus(edge.a()).mul(.9997),
                                origin.plus(edge.b()).mul(.9997),
                                GRID_COLOR);
                }
                draw(out);
                RenderSystem.disableDepthTest();
            }
            out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            V extent = draft.extent();
            if (view.path() == null)
                box(pose, out, offset, extent, view.volume() == null ? 0x997adbf5 : 0xec64ecce);
            var first = view.volume() == null ? base : view.volume().first();
            V anchor = Coordinates.v(first).minus(eye);
            if (view.path() == null && view.volume() != null) {
                box(pose, out, anchor, V.ONE, 0xb576beff);
                box(pose, out, Coordinates.v(view.volume().second()).minus(eye), V.ONE, 0xcaffcc63);
            }
            if (view.path() == null
                    && view.resizing()
                    && view.hover() != null
                    && !view.hover().equals(first)) {
                previewBox(pose, out, anchor, Coordinates.v(view.hover()).minus(eye));
            }
            if (view.paint() != null) {
                var paint = view.paint();
                V last = null;
                for (V p : paint.points()) {
                    if (last != null)
                        line(pose, out, offset.plus(last), offset.plus(p), 0xff67dfff);
                    last = p;
                }
                if (last != null && paint.cursor() != null)
                    line(pose, out, offset.plus(last), offset.plus(paint.cursor()), 0xffefbd60);
                if (paint.points().size() >= 3)
                    line(
                            pose,
                            out,
                            offset.plus(last),
                            offset.plus(paint.points().get(0)),
                            0xff67dfff);
                draw(out);
                out.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                int tint =
                        paint.mode() == DecalDraft.Mode.ERASE
                                ? 0x99ff5738
                                : paint.material().startsWith("#")
                                        ? 0xa0000000
                                                | Integer.parseInt(
                                                        paint.material().substring(1), 16)
                                        : 0x9957f4c5;
                for (Tri t : paint.fill())
                    for (V p : t.points()) vertex(pose, out, offset.plus(p), tint);
                draw(out);
                PointMarkers.render(
                        paint.points(),
                        paint.cursor(),
                        offset,
                        pose,
                        out,
                        e.getProjectionMatrix().m11());
                return;
            }
            if (preview != null) {
                if (live && !view.throughSurface()) RenderSystem.enableDepthTest();
                if (!preview.sections().isEmpty()) {
                    for (Face f : draft.faces()) wire(f, offset, pose, out);
                    if (draft.active() != null) wire(draft.active(), offset, pose, out);
                    for (long key : preview.sections().keySet()) {
                        var origin =
                                Coordinates.v(net.minecraft.core.SectionPos.of(key).origin())
                                        .minus(eye);
                        var lo = origin.max(offset);
                        var hi = origin.plus(V.ONE.mul(16)).min(offset.plus(extent));
                        if (origin.sq() < 128 * 128) box(pose, out, lo, hi.minus(lo), 0x5557f4c5);
                    }
                }
                int color = preview.removal() ? 0xffff795b : 0xff57f4c5;
                preview.nearby(
                        eye,
                        24,
                        (p, m) -> {
                            V origin = Coordinates.v(p).minus(eye);
                            for (var edge : Outline.features(m))
                                line(
                                        pose,
                                        out,
                                        origin.plus(edge.a()).mul(live ? .9998 : 1),
                                        origin.plus(edge.b()).mul(live ? .9998 : 1),
                                        color);
                        });
            } else {
                for (Face f : draft.faces()) wire(f, offset, pose, out);
                if (draft.active() != null) wire(draft.active(), offset, pose, out);
                V prev = null;
                for (V p : draft.points()) {
                    if (prev != null && draft.active() == null)
                        line(pose, out, offset.plus(prev), offset.plus(p), 0xff67dfff);
                    prev = p;
                }
            }
            draw(out);
            if (preview == null)
                PointMarkers.render(draft, offset, pose, out, e.getProjectionMatrix().m11());
            else {
                out.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                if (live) {
                    RenderSystem.enablePolygonOffset();
                    RenderSystem.polygonOffset(-1f, -4f);
                }
                int fill =
                        preview.removal()
                                ? (live ? 0x90ff472b : 0x32ff694b)
                                : (live ? 0x7657f4c5 : 0x3232edcf);
                preview.nearby(
                        eye,
                        24,
                        (p, m) -> {
                            V origin = Coordinates.v(p).minus(eye);
                            for (Tri t : m.triangles())
                                for (V v : t.points()) vertex(pose, out, origin.plus(v), fill);
                        });
                draw(out);
            }
        } finally {
            if (live) {
                RenderSystem.polygonOffset(0, 0);
                RenderSystem.disablePolygonOffset();
            }
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    static void grid(PoseStack.Pose pose, VertexConsumer out, V offset, List<Mesh.Edge> edges) {
        for (var edge : edges)
            line(
                    pose,
                    out,
                    offset.plus(edge.a()).mul(.9997),
                    offset.plus(edge.b()).mul(.9997),
                    GRID_COLOR);
    }

    private static void path(PathDraft.View path, V eye, PoseStack.Pose pose, VertexConsumer out) {
        V previous = null;
        for (int i = 0; i <= path.points().size(); i++) {
            boolean hover = i == path.points().size();
            if (hover && path.hover() == null) break;
            var point = hover ? path.hover() : path.points().get(i);
            var pos = PathLines.center(point).minus(eye);
            if (previous != null) {
                line(pose, out, previous, pos, hover ? 0xffffc044 : 0xff56fcfa);
                if (pos.sq() < 256 * 256 || previous.sq() < 256 * 256 || path.points().size() < 256)
                    PathLines.segment(
                            previous,
                            pos,
                            path.profile(),
                            (a, b) -> line(pose, out, a, b, 0x9a56efba));
            }
            previous = pos;
            if (pos.sq() < 256 * 256 || i == path.selected())
                box(
                        pose,
                        out,
                        pos.minus(V.ONE.mul(.5)),
                        V.ONE,
                        i == path.selected() ? 0xffffb235 : 0xff75aeff);
        }
    }

    private static void previewBox(PoseStack.Pose pose, VertexConsumer out, V first, V other) {
        V lo = first.min(other);
        box(pose, out, lo, first.max(other).minus(lo).plus(V.ONE), 0xdfffcc63);
    }

    static void box(PoseStack.Pose pose, VertexConsumer out, V origin, V size, int color) {
        for (int a = 0; a < 3; a++) {
            int b = (a + 1) % 3, c = (a + 2) % 3;
            for (int i = 0; i < 4; i++) {
                V start =
                        origin.plus(V.AXES.get(b).mul(size.get(b) * (i & 1)))
                                .plus(V.AXES.get(c).mul(size.get(c) * (i >> 1)));
                line(pose, out, start, start.plus(V.AXES.get(a).mul(size.get(a))), color);
            }
        }
    }

    static void draw(BufferBuilder b) {
        var data = b.endOrDiscardIfEmpty();
        if (data != null) BufferUploader.drawWithShader(data);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, V p, int color) {
        out.vertex(pose.pose(), (float) p.x(), (float) p.y(), (float) p.z())
                .color(color)
                .endVertex();
    }

    private static void line(PoseStack.Pose pose, VertexConsumer out, V a, V b, int color) {
        vertex(pose, out, a, color);
        vertex(pose, out, b, color);
    }

    static void wire(Face f, V offset, PoseStack.Pose pose, VertexConsumer out) {
        int n = f.minDiv() == 1 ? 1 : 8;
        for (int j = 0; j <= n; j++)
            for (int i = 0; i <= n; i++) {
                if (f.corners() == 3 && i + j >= n) continue;
                double u = (double) i / n, v = (double) j / n, h = 1.0 / n;
                V p = offset.plus(f.eval(u, v));
                if (i < n) line(pose, out, p, offset.plus(f.eval(u + h, v)), 0xff58f6c4);
                if (j < n) line(pose, out, p, offset.plus(f.eval(u, v + h)), 0xff58f6c4);
            }
    }
}
