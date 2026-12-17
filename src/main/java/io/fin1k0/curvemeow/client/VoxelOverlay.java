package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.tr;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.editor.SurfaceGrid;
import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.util.*;

final class VoxelOverlay {
    private static final SurfaceGrid grid = new SurfaceGrid();

    static void hud(GuiGraphics gui, VoxelTool.View view, boolean pending) {
        var lines = new ArrayList<String>();
        lines.add(tr("voxel.title") + "   " + tr("hud.grid", view.grid()));
        if (view.locked()) {
            V p = view.remove().index();
            lines.add(tr("voxel.lock", (int) p.x(), (int) p.y(), (int) p.z()));
            lines.add(tr(view.reachable() ? "voxel.click" : "voxel.aim"));
        } else lines.add(tr("voxel.free"));
        lines.add(tr("voxel.arrows"));
        lines.add(GridControls.hint());
        lines.add(pending ? tr("hud.wait") : tr("voxel.undo", EditorKeys.label(GLFW_KEY_Z)));
        EditorHud.drawHud(gui, lines);
    }

    static void render(RenderLevelStageEvent event, VoxelTool.View view, Level level) {
        if (view.remove() == null) return;
        V eye = Coordinates.v(event.getCamera().getPosition()),
                block = view.remove().block(),
                offset = block.minus(eye);
        if (offset.sq() > 256) return;
        var pose = event.getPoseStack().last();
        var out = Tesselator.getInstance().getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            if (ClientConfig.GRID_VISIBLE.get()) {
                Mesh mesh = WorldQueries.current(level, WorldQueries.pos(block)).shape().mesh();
                out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
                EditorOverlay.grid(pose, out, offset, grid.lines(mesh, view.grid()));
                EditorOverlay.draw(out);
            }
            RenderSystem.disableDepthTest();
            out.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            V size = V.ONE.mul(1.0 / view.grid());
            EditorOverlay.box(pose, out, offset, V.ONE, view.locked() ? 0xb0ffce54 : 0x807adbf5);
            if (view.locked())
                EditorOverlay.box(
                        pose,
                        out,
                        view.remove().min().minus(eye),
                        size,
                        view.reachable() ? 0xffffd04f : 0x99999999);
            else {
                EditorOverlay.box(pose, out, view.remove().min().minus(eye), size, 0xffff694c);
                EditorOverlay.box(pose, out, view.add().min().minus(eye), size, 0xff47ffcc);
            }
            EditorOverlay.draw(out);
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }
}
