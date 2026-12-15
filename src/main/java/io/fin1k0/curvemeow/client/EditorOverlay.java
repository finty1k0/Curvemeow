package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.EditorKeys.label;
import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.ToolKind;

import net.minecraft.client.renderer.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class EditorOverlay {
    private static final EditSession session = Editor.INSTANCE.session;

    static String xyz(V p) {
        return String.format(Locale.ROOT, "%.4f  %.4f  %.4f", p.x(), p.y(), p.z());
    }

    private static String axis(V v) {
        return (v.dot(V.ONE) > 0 ? "+" : "-") + (v.x() != 0 ? "X" : v.y() != 0 ? "Y" : "Z");
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post e) {
        if (!session.enabled || session.mc.screen != null || session.mc.options.hideGui) return;
        var gui = e.getGuiGraphics();
        var lines = new ArrayList<String>();
        if (session.target == null) return;
        var kind = ToolKind.of(session.mc.player.getMainHandItem());
        var draft = session.draft;
        var cut = Editor.INSTANCE.cut;
        var preview = session.preview != null ? session.preview : cut.shown();
        var mode = modeName(kind == ToolKind.CUT ? Draft.Mode.CUT : draft.mode);
        lines.add(
                session.target.toShortString()
                        + "    "
                        + tr("panel.grid", draft.grid)
                        + "    "
                        + (draft.multi() ? tr("hud.multi", mode) : mode));
        if (preview != null) {
            lines.add(preview.label().getString());
            if (kind == ToolKind.CUT && preview.removal())
                lines.add(tr(cut.manual() ? "tool.manual_cut" : "tool.live_cut"));
            else
                lines.add(
                        kind == ToolKind.ADD && !draft.faces.isEmpty()
                                ? tr("tool.confirm")
                                : tr("hud.preview", label(GLFW_KEY_TAB), label(GLFW_KEY_ENTER)));
        } else if (kind == ToolKind.CUT && (!draft.faces.isEmpty() || draft.active != null)) {
            lines.add(tr("tool.aim_cut"));
        } else {
            if (kind == ToolKind.TRIANGLE || kind == ToolKind.QUAD) {
                int corners =
                        draft.points.isEmpty()
                                ? (kind == ToolKind.TRIANGLE ? 3 : 4)
                                : draft.corners;
                lines.add(
                        (corners == 3 ? "TRI" : "QUAD")
                                + (draft.curved ? (corners == 3 ? 6 : 9) : corners)
                                + "    "
                                + (draft.cursor == null ? "—" : xyz(draft.cursor)));
                String lockLabel =
                        session.draft.locked()
                                ? tr(
                                        "hud.lock",
                                        axis(session.draft.axes.get(0)),
                                        axis(session.draft.axes.get(1)),
                                        axis(session.draft.axes.get(2)))
                                : tr("hud.free");
                lines.add(
                        tr(
                                "hud.points",
                                lockLabel,
                                session.draft.faces.size(),
                                session.draft.points.size(),
                                corners));
                lines.add(
                        session.draft.active != null
                                ? tr("hud.node", label(GLFW_KEY_N), label(GLFW_KEY_C))
                                : tr("hud.pick", label(GLFW_KEY_TAB)));
            } else if (kind != null) lines.add(tr("tool.ready"));
        }
        lines.add(
                session.pending == null
                        ? tr(
                                "tool.more",
                                Tool.PANEL.getTranslatedKeyMessage().getString(),
                                label(GLFW_KEY_Z))
                        : tr("hud.wait"));
        int y = 8;
        for (String line : lines) {
            gui.fill(6, y - 2, 16 + session.mc.font.width(line), y + 10, 0xb0111b25);
            gui.drawString(session.mc.font, line, 11, y, y == 8 ? 0x77efd6 : 0xffffff);
            y += 12;
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!session.enabled
                || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var cut = Editor.INSTANCE.cut;
        var preview = cut.render(e.getCamera());
        boolean live = preview != null && preview == cut.shown();
        var base = session.target;
        if (base == null) return;
        V eye = Cells.v(e.getCamera().getPosition()), offset = Cells.v(base).minus(eye);
        BufferBuilder out = Tesselator.getInstance().getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            var pose = e.getPoseStack().last();
            if (session.target != null) {
                for (V axis : V.AXES)
                    for (int i = 0; i < 4; i++) {
                        int a = V.AXES.indexOf(axis);
                        V start =
                                offset.plus(V.AXES.get((a + 1) % 3).mul(i & 1))
                                        .plus(V.AXES.get((a + 2) % 3).mul(i >> 1));
                        line(pose, out, start, start.plus(axis), 0x997adbf5);
                    }
            }
            if (preview != null) {
                if (live && !cut.throughSurface()) RenderSystem.enableDepthTest();
                int color = preview.removal() ? 0xffff795b : 0xff57f4c5;
                preview.meshes()
                        .forEach(
                                (p, m) -> {
                                    V origin = Cells.v(p).minus(eye);
                                    for (var edge : Outline.features(m))
                                        line(
                                                pose,
                                                out,
                                                origin.plus(edge.a()).mul(live ? .9998 : 1),
                                                origin.plus(edge.b()).mul(live ? .9998 : 1),
                                                color);
                                });
            } else {
                for (Face f : session.draft.faces) wire(f, offset, pose, out);
                if (session.draft.active != null) wire(session.draft.active, offset, pose, out);
                V prev = null;
                for (V p : session.draft.points) {
                    if (prev != null && session.draft.active == null)
                        line(pose, out, offset.plus(prev), offset.plus(p), 0xff67dfff);
                    prev = p;
                }
            }
            draw(out);
            if (preview == null) markers(offset, pose, out);
            else {
                out.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                if (live) {
                    RenderSystem.enablePolygonOffset();
                    RenderSystem.polygonOffset(-1f, -4f);
                }
                int fill = live ? 0x90ff472b : preview.removal() ? 0x32ff694b : 0x3232edcf;
                preview.meshes()
                        .forEach(
                                (p, m) -> {
                                    V origin = Cells.v(p).minus(eye);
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

    // Vanilla's line shader expands the segments in screen space. Keep this pass
    // separate from the block outline and wireframe, which retain their fine lines.
    private static void markers(V offset, PoseStack.Pose pose, BufferBuilder out) {
        var draft = session.draft;
        if (draft.cursor == null && draft.points.isEmpty() && draft.active == null) return;
        float previous = RenderSystem.getShaderLineWidth();
        try {
            RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
            RenderSystem.lineWidth(ClientConfig.MARKER_WIDTH.get());
            out.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            if (draft.active != null)
                for (int i = draft.corners; i < draft.active.nodes().size(); i++)
                    mark(offset.plus(draft.active.point(i)), pose, out, 0xffffbf58);
            for (V p : draft.points) mark(offset.plus(p), pose, out, 0xff67dfff);
            if (draft.cursor != null) mark(offset.plus(draft.cursor), pose, out, 0xffff6347);
            draw(out);
        } finally {
            RenderSystem.lineWidth(previous);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
        }
    }

    private static void mark(V p, PoseStack.Pose pose, VertexConsumer out, int color) {
        for (V axis : V.AXES)
            Outline.line(pose, out, p.minus(axis.mul(.045)), p.plus(axis.mul(.045)), color);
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
