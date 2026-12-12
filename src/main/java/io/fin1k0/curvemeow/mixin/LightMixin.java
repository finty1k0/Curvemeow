package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.Cells;

import net.minecraft.client.renderer.*;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
abstract class LightMixin {
    // Slanted quads sample their own voxel. Approximate incident light from the six neighbors.
    @Inject(
            method =
                    "getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"),
            cancellable = true)
    private static void curvemeow$light(
            BlockAndTintGetter level,
            BlockState state,
            BlockPos p,
            CallbackInfoReturnable<Integer> result) {
        if (Cells.matching(level, p, state) == null) return;
        int sky = LightTexture.sky(result.getReturnValue()),
                block = LightTexture.block(result.getReturnValue());
        for (Direction d : Direction.values()) {
            var q = p.relative(d);
            sky = Math.max(sky, level.getBrightness(LightLayer.SKY, q));
            block = Math.max(block, level.getBrightness(LightLayer.BLOCK, q) - 1);
        }
        result.setReturnValue(LightTexture.pack(block, sky));
    }
}
