package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.core.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Entity.class)
abstract class EntityMixin {
    @Inject(method = "collide", at = @At("HEAD"), cancellable = true)
    private void curvemeow$move(Vec3 move, CallbackInfoReturnable<Vec3> ret) {
        Vec3 result = Physics.collide((Entity) (Object) this, move);
        if (result != null) ret.setReturnValue(result);
    }
}
