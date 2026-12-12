package io.fin1k0.curvemeow.mixin;

import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.client.SurfaceQuad;

import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelBlockRenderer.class)
abstract class LightMixin {
    @Inject(method = "putQuadData", at = @At("HEAD"), cancellable = true)
    private void curvemeow$light(
            BlockAndTintGetter level,
            BlockState state,
            BlockPos pos,
            VertexConsumer out,
            PoseStack.Pose pose,
            BakedQuad quad,
            float a,
            float b,
            float c,
            float d,
            int i,
            int j,
            int k,
            int l,
            int overlay,
            CallbackInfo ci) {
        if (quad instanceof SurfaceQuad surface) {
            surface.light(level, state, pos, out, pose, overlay);
            ci.cancel();
        }
    }
}
