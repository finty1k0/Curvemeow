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

@Mixin(net.minecraft.client.renderer.chunk.RenderChunkRegion.class)
abstract class RenderRegionMixin implements Cells.RegionView {
    @Shadow @Final protected Level level;

    public Level curvemeow$level() {
        return level;
    }
}
