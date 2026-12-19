package io.finty.curvemeow.mixin;

import io.finty.curvemeow.forge.LevelHooks;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(Level.class)
abstract class LevelMixin implements LevelHooks {}
