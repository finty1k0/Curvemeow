package io.fin1k0.curvemeow.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.geometry.V;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;

import org.joml.Vector3f;

/** Separate point pass so the shape and width never affect the wireframe. */
final class PointMarkers {
    private final PoseStack.Pose pose;
    private final BufferBuilder out;
    private final boolean square = ClientConfig.SQUARE_DOTS.get();
    private final int size = square ? ClientConfig.DOT_SIZE.get() : ClientConfig.MARKER_WIDTH.get();
    private final float halfSizeAtUnitDepth;

    private PointMarkers(PoseStack.Pose pose, BufferBuilder out, float projectionY) {
        this.pose = pose;
        this.out = out;
        int height = Minecraft.getInstance().getWindow().getHeight();
        halfSizeAtUnitDepth = size / Math.max(1f, height * Math.abs(projectionY));
    }

    static void render(
            EditorView.Sketch draft,
            V offset,
            PoseStack.Pose pose,
            BufferBuilder out,
            float projectionY) {
        render(
                draft.points(),
                draft.cursor(),
                draft.active(),
                draft.corners(),
                offset,
                pose,
                out,
                projectionY);
    }

    static void render(
            java.util.List<V> points,
            V cursor,
            V offset,
            PoseStack.Pose pose,
            BufferBuilder out,
            float projectionY) {
        render(points, cursor, null, 0, offset, pose, out, projectionY);
    }

    private static void render(
            java.util.List<V> points,
            V cursor,
            io.fin1k0.curvemeow.geometry.Face face,
            int corners,
            V offset,
            PoseStack.Pose pose,
            BufferBuilder out,
            float projectionY) {
        if (cursor == null && points.isEmpty() && face == null) return;
        var markers = new PointMarkers(pose, out, projectionY);
        float previous = RenderSystem.getShaderLineWidth();
        try {
            if (markers.square) {
                out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            } else {
                RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
                RenderSystem.lineWidth(markers.size);
                out.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            }
            if (face != null)
                for (int i = corners; i < face.nodes().size(); i++)
                    markers.draw(offset.plus(face.point(i)), 0xffffbf58);
            for (V p : points) markers.draw(offset.plus(p), 0xff67dfff);
            if (cursor != null) markers.draw(offset.plus(cursor), 0xffff6347);
            var data = out.endOrDiscardIfEmpty();
            if (data != null) BufferUploader.drawWithShader(data);
        } finally {
            if (!markers.square) {
                RenderSystem.lineWidth(previous);
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
            }
        }
    }

    private void draw(V p, int color) {
        Vector3f center =
                pose.pose()
                        .transformPosition(
                                (float) p.x(), (float) p.y(), (float) p.z(), new Vector3f());
        if (center.z >= 0) return;
        float half = -center.z * halfSizeAtUnitDepth;
        if (square) {
            // Corners in view space keep a square silhouette for every camera angle.
            out.vertex(center.x - half, center.y - half, center.z).color(color).endVertex();
            out.vertex(center.x + half, center.y - half, center.z).color(color).endVertex();
            out.vertex(center.x + half, center.y + half, center.z).color(color).endVertex();
            out.vertex(center.x - half, center.y + half, center.z).color(color).endVertex();
        } else {
            // Keep at least one line width of each arm outside the center.
            double radius = Math.max(.045, 3 * half);
            for (V axis : V.AXES)
                Outline.line(pose, out, p.minus(axis.mul(radius)), p.plus(axis.mul(radius)), color);
        }
    }
}
