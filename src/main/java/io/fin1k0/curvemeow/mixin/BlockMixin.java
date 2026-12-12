package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Block.class)
abstract class BlockMixin {
    @Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
    private static void curvemeow$neighbor(
            BlockState state,
            BlockGetter l,
            BlockPos pos,
            Direction side,
            BlockPos neighbor,
            CallbackInfoReturnable<Boolean> ret) {
        if (Cells.get(l, neighbor) != null) ret.setReturnValue(true);
    }
}
