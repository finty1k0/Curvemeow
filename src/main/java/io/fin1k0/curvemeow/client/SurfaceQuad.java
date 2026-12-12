package io.fin1k0.curvemeow.client;

import com.mojang.blaze3d.vertex.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.lighting.*;

/**
 * Only our triangles need the position/normal based lighter. Vanilla's AO remap assumes four
 * distinct axis-aligned corners and cannot map a triangle's repeated last vertex correctly.
 */
public final class SurfaceQuad extends BakedQuad {
    private static final ThreadLocal<QuadLighter> SMOOTH =
            ThreadLocal.withInitial(
                    () -> new SmoothQuadLighter(Minecraft.getInstance().getBlockColors()));
    private static final ThreadLocal<QuadLighter> FLAT =
            ThreadLocal.withInitial(
                    () -> new FlatQuadLighter(Minecraft.getInstance().getBlockColors()));
    private final boolean last;

    SurfaceQuad(BakedQuad q, boolean last) {
        super(q.getVertices(), -1, q.getDirection(), q.getSprite(), true, true);
        this.last = last;
    }

    public void light(
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            VertexConsumer out,
            PoseStack.Pose pose,
            int overlay) {
        QuadLighter lighter =
                (Minecraft.useAmbientOcclusion() && state.getLightEmission(level, pos) == 0
                                ? SMOOTH
                                : FLAT)
                        .get();
        try {
            lighter.setup(level, pos, state);
            lighter.process(out, pose, this, overlay);
        } finally {
            if (last) lighter.reset();
        }
    }
}
