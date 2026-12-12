package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Editor.*;
import static io.fin1k0.curvemeow.client.EditorKeys.label;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.renderer.*;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class Tool {
    static final KeyMapping PANEL = new KeyMapping("key.curvemeow.open", GLFW_KEY_K, "CurveMeow");

    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent e) {
            e.register(PANEL);
            EditorKeys.register(e);
        }
    }

    @SubscribeEvent
    public static void tickEnd(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Editor.tick();
        while (PANEL.consumeClick()) {
            if (mc.player == null || mc.screen != null) continue;
            if (!mc.player.isCreative()) {
                say("请先进入创造模式");
                continue;
            }
            enabled = true;
            Editor.tick();
            mc.setScreen(new Panel());
        }
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        stop();
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        if (!enabled || mc.screen != null || !e.isUseItem()) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() == InteractionHand.MAIN_HAND) attempt(Editor::right);
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent e) {
        if (!enabled || mc.screen != null) return;
        e.setCanceled(true);
        draft.changeGrid(e.getScrollDelta() > 0 ? 1 : -1);
    }

    static String xyz(V p) {
        return String.format(Locale.ROOT, "%.4f  %.4f  %.4f", p.x(), p.y(), p.z());
    }

    private static String axis(V v) {
        return (v.dot(V.ONE) > 0 ? "+" : "-") + (v.x() != 0 ? "X" : v.y() != 0 ? "Y" : "Z");
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post e) {
        if (!enabled || mc.screen != null || mc.options.hideGui) return;
        var gui = e.getGuiGraphics();
        var lines = new ArrayList<String>();
        lines.add(
                "CurveMeow   ·   "
                        + (draft.multi() ? "跨格 " : "")
                        + draft.mode
                        + "   /   "
                        + (draft.corners == 3 ? "TRI" : "QUAD")
                        + (draft.curved ? (draft.corners == 3 ? 6 : 9) : draft.corners)
                        + "   /   1:"
                        + draft.grid);
        if (preview != null) {
            lines.add(preview.label());
            lines.add(label(GLFW_KEY_TAB) + " 切换   " + label(GLFW_KEY_ENTER) + " 提交   Esc 返回");
        } else {
            lines.add(
                    (target == null ? "瞄准" : target.toShortString())
                            + "    "
                            + (draft.cursor == null ? "—" : xyz(draft.cursor)));
            lines.add(
                    (draft.locked()
                                    ? "锁定  →"
                                            + axis(draft.axes.get(0))
                                            + "  ↑"
                                            + axis(draft.axes.get(1))
                                            + "  ⇧↑"
                                            + axis(draft.axes.get(2))
                                    : "自由")
                            + "   面 "
                            + draft.faces.size()
                            + "   点 "
                            + draft.points.size()
                            + "/"
                            + draft.corners);
            lines.add(
                    draft.active != null
                            ? label(GLFW_KEY_N) + " 切换插值点   " + label(GLFW_KEY_C) + " 平曲   右键确认面"
                            : "右键选点   方向键移动   " + label(GLFW_KEY_TAB) + " 预览");
        }
        lines.add(
                pending == null
                        ? PANEL.getTranslatedKeyMessage().getString()
                                + " 面板     Ctrl+"
                                + label(GLFW_KEY_Z)
                                + " 撤销     Esc 返回"
                        : "等待服务端确认…");
        int y = 8;
        for (String line : lines) {
            gui.fill(6, y - 2, 16 + mc.font.width(line), y + 10, 0xb0111b25);
            gui.drawString(mc.font, line, 11, y, y == 8 ? 0x77efd6 : 0xffffff);
            y += 12;
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!enabled || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;
        var base = target == null ? hover : target;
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
            if (preview != null) {
                int color = preview.label().startsWith("移除") ? 0xffff795b : 0xff57f4c5;
                preview.meshes()
                        .forEach(
                                (p, m) -> {
                                    V origin = Cells.v(p).minus(eye);
                                    for (var edge : Outline.features(m))
                                        line(
                                                pose,
                                                out,
                                                origin.plus(edge.a()),
                                                origin.plus(edge.b()),
                                                color);
                                });
            } else {
                for (Face f : draft.faces) wire(f, offset, pose, out);
                if (draft.active != null) {
                    wire(draft.active, offset, pose, out);
                    for (int i = draft.corners; i < draft.active.nodes().size(); i++)
                        mark(offset.plus(draft.active.point(i)), pose, out, 0xffffbf58);
                }
                V prev = null;
                for (V p : draft.points) {
                    mark(offset.plus(p), pose, out, 0xff67dfff);
                    if (prev != null)
                        line(pose, out, offset.plus(prev), offset.plus(p), 0xff67dfff);
                    prev = p;
                }
                if (draft.cursor != null) mark(offset.plus(draft.cursor), pose, out, 0xffff6347);
            }
            draw(out);
            if (preview != null) {
                out.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
                int fill = preview.label().startsWith("移除") ? 0x32ff694b : 0x3232edcf;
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

    static void mark(V p, PoseStack.Pose pose, VertexConsumer out, int color) {
        for (V axis : V.AXES)
            line(pose, out, p.minus(axis.mul(.045)), p.plus(axis.mul(.045)), color);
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
