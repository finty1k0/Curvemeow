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

@Mixin(net.minecraft.world.level.block.piston.PistonBaseBlock.class)
abstract class PistonMixin {
    @Inject(method = "isPushable", at = @At("HEAD"), cancellable = true)
    private static void curvemeow$fixed(
            BlockState state,
            Level level,
            BlockPos pos,
            Direction d,
            boolean destroy,
            Direction from,
            CallbackInfoReturnable<Boolean> ret) {
        if (Cells.matching(level, pos, state) != null) ret.setReturnValue(false);
    }
}
