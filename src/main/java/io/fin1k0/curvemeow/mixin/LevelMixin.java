package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.LevelHooks;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(Level.class)
abstract class LevelMixin implements LevelHooks {}
