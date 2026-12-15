package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.EditorKeys.label;
import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.editor.SurfaceGrid;
import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.forge.Coordinates;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.ToolKind;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class EditorOverlay {
    private static final EditSession session = Editor.INSTANCE.session;

    private static final SurfaceGrid GRID = new SurfaceGrid();
    private static final int GRID_COLOR = 0x80e0e0e0;

    static String xyz(V p) {
        return String.format(Locale.ROOT, "%.4f  %.4f  %.4f", p.x(), p.y(), p.z());
    }

    private static String axis(V v) {
        return (v.dot(V.ONE) > 0 ? "+" : "-") + (v.x() != 0 ? "X" : v.y() != 0 ? "Y" : "Z");
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post e) {
        if (!session.enabled() || session.mc.screen != null || session.mc.options.hideGui) return;
        var gui = e.getGuiGraphics();
        var lines = new ArrayList<String>();
        if (session.firstCorner() != null) {
            lines.add(tr("hud.corner_position", session.firstCorner().toShortString()));
            if (session.hover() != null) {
                V d = Coordinates.v(session.hover()).minus(Coordinates.v(session.firstCorner()));
                int x = 1 + (int) Math.abs(d.x()),
                        y = 1 + (int) Math.abs(d.y()),
                        z = 1 + (int) Math.abs(d.z());
                lines.add(tr("hud.volume", x, y, z, x * y * z));
            }
            lines.add(tr("hud.first_corner"));
            lines.add(tr("hud.single_corner"));
            drawHud(gui, lines);
            return;
        }
        if (session.target() == null) return;
        var kind = ToolKind.of(session.mc.player.getMainHandItem());
        var draft = session.draft;
        var focus = Editor.INSTANCE.focus;
        var preview = session.preview() != null ? session.preview() : focus.shown();
        boolean adding = kind == ToolKind.ADD || kind != ToolKind.CUT && draft.adding();
        String mode = tr(adding ? "mode.add" : "mode.cut");
        lines.add(
                session.target().toShortString()
                        + "    "
                        + tr("hud.grid", draft.grid())
                        + "    "
                        + mode);
        if (session.volume() != null) {
            var box = session.volume().box;
            V size = box.size();
            lines.add(
                    tr(
                            "hud.volume",
                            (int) size.x(),
                            (int) size.y(),
                            (int) size.z(),
                            session.volume().versions.size()));
            if (!session.volume().current(session.mc.level)) lines.add(tr("edit.volume_stale"));
        }
        if (kind == ToolKind.SELECT) {
            lines.add(tr("hud.second_corner"));
            lines.add(GridControls.hint());
        }
        if (preview != null) {
            lines.add(preview.label().getString());
            if (kind == ToolKind.CUT && preview.removal())
                lines.add(tr(focus.manual() ? "tool.manual_cut" : "tool.live_cut"));
            else if (kind == ToolKind.ADD && !preview.removal())
                lines.add(
                        tr(
                                session.preview() == preview
                                        ? "tool.confirm"
                                        : focus.manual() ? "tool.manual_add" : "tool.live_add"));
            else lines.add(tr("hud.preview", label(GLFW_KEY_TAB), label(GLFW_KEY_ENTER)));
        } else if ((kind == ToolKind.CUT || kind == ToolKind.ADD)
                && (!draft.faces().isEmpty() || draft.active() != null)) {
            lines.add(tr(kind == ToolKind.ADD ? "tool.aim_add" : "tool.aim_cut"));
        } else {
            if (kind == ToolKind.TRIANGLE || kind == ToolKind.QUAD) {
                int corners =
                        draft.points().isEmpty()
                                ? (kind == ToolKind.TRIANGLE ? 3 : 4)
                                : draft.corners();
                lines.add(
                        (corners == 3 ? "TRI" : "QUAD")
                                + (draft.curved() ? (corners == 3 ? 6 : 9) : corners)
                                + "    "
                                + (draft.cursor() == null ? "—" : xyz(draft.cursor())));
                String lockLabel =
                        session.draft.locked()
                                ? tr(
                                        "hud.lock",
                                        axis(session.draft.axes().get(0)),
                                        axis(session.draft.axes().get(1)),
                                        axis(session.draft.axes().get(2)))
                                : tr("hud.free");
                lines.add(
                        tr(
                                "hud.points",
                                lockLabel,
                                session.draft.faces().size(),
                                session.draft.points().size(),
                                corners));
                lines.add(
                        session.draft.active() != null
                                ? tr("hud.node", label(GLFW_KEY_N), label(GLFW_KEY_C))
                                : tr("hud.pick", label(GLFW_KEY_TAB)));
            } else if (kind != null) lines.add(tr("tool.ready"));
        }
        lines.add(session.pending() == null ? tr("tool.more", label(GLFW_KEY_Z)) : tr("hud.wait"));
        drawHud(gui, lines);
    }

    private static void drawHud(GuiGraphics gui, List<String> lines) {
        int y = 8;
        for (String line : lines) {
            gui.fill(6, y - 2, 16 + session.mc.font.width(line), y + 10, 0xb0111b25);
            gui.drawString(session.mc.font, line, 11, y, y == 8 ? 0x77efd6 : 0xffffff);
            y += 12;
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!session.enabled()
                || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var focus = Editor.INSTANCE.focus;
        var preview = focus.render(e.getCamera());
        boolean live = preview != null && preview == focus.shown();
        var base = session.firstCorner() != null ? session.firstCorner() : session.target();
        if (base == null) return;
        V eye = Coordinates.v(e.getCamera().getPosition()), offset = Coordinates.v(base).minus(eye);
        BufferBuilder out = Tesselator.getInstance().getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var pose = e.getPoseStack().last();
            if (session.firstCorner() != null) {
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                if (session.hover() != null && !session.hover().equals(base)) {
                    V other = Coordinates.v(session.hover()).minus(eye);
                    previewBox(pose, out, offset, other);
                    box(pose, out, other, V.ONE, 0xeaffcc63);
                }
                box(pose, out, offset, V.ONE, 0xf076beff);
                draw(out);
                return;
            }
            if (preview == null && ClientConfig.GRID_VISIBLE.get()) {
                RenderSystem.enableDepthTest();
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                if (session.volume() == null)
                    grid(
                            pose,
                            out,
                            offset,
                            GRID.lines(session.current().shape().mesh(), session.draft.grid()));
                else
                    for (var target : session.volume().versions) {
                        var p = target.pos();
                        if (session.mc.level.getBlockState(p).isAir()) continue;
                        Mesh mesh =
                                io.fin1k0.curvemeow.forge.WorldQueries.current(session.mc.level, p)
                                        .shape()
                                        .mesh();
                        V origin = Coordinates.v(p).minus(eye);
                        grid(
                                pose,
                                out,
                                origin,
                                session.volume().grid(p, mesh, session.draft.grid()));
                        for (var edge : Outline.features(mesh))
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
            V extent = session.draft.extent();
            box(pose, out, offset, extent, session.volume() == null ? 0x997adbf5 : 0xec64ecce);
            var first = session.volume() == null ? base : session.volume().first;
            V anchor = Coordinates.v(first).minus(eye);
            if (session.volume() != null) {
                box(pose, out, anchor, V.ONE, 0xb576beff);
                box(
                        pose,
                        out,
                        Coordinates.v(session.volume().second).minus(eye),
                        V.ONE,
                        0xcaffcc63);
            }
            if (ToolKind.of(session.mc.player.getMainHandItem()) == ToolKind.SELECT
                    && session.hover() != null
                    && !session.hover().equals(first)
                    && !session.hasWork()
                    && session.mc.options.keyShift.isDown()) {
                previewBox(pose, out, anchor, Coordinates.v(session.hover()).minus(eye));
            }
            if (preview != null) {
                if (live && !focus.throughSurface()) RenderSystem.enableDepthTest();
                int color = preview.removal() ? 0xffff795b : 0xff57f4c5;
                preview.meshes()
                        .forEach(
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
                for (Face f : session.draft.faces()) wire(f, offset, pose, out);
                if (session.draft.active() != null) wire(session.draft.active(), offset, pose, out);
                V prev = null;
                for (V p : session.draft.points()) {
                    if (prev != null && session.draft.active() == null)
                        line(pose, out, offset.plus(prev), offset.plus(p), 0xff67dfff);
                    prev = p;
                }
            }
            draw(out);
            if (preview == null)
                PointMarkers.render(
                        session.draft, offset, pose, out, e.getProjectionMatrix().m11());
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
                preview.meshes()
                        .forEach(
                                (p, m) -> {
                                    V origin = Coordinates.v(p).minus(eye);
                                    for (Tri t : m.triangles())
                                        for (V v : t.points())
                                            vertex(pose, out, origin.plus(v), fill);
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

    private static void grid(
            PoseStack.Pose pose, VertexConsumer out, V offset, List<Mesh.Edge> edges) {
        for (var edge : edges)
            line(
                    pose,
                    out,
                    offset.plus(edge.a()).mul(.9997),
                    offset.plus(edge.b()).mul(.9997),
                    GRID_COLOR);
    }

    private static void previewBox(PoseStack.Pose pose, VertexConsumer out, V first, V other) {
        V lo = first.min(other);
        box(pose, out, lo, first.max(other).minus(lo).plus(V.ONE), 0xdfffcc63);
    }

    private static void box(PoseStack.Pose pose, VertexConsumer out, V origin, V size, int color) {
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

    private static void draw(BufferBuilder b) {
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
