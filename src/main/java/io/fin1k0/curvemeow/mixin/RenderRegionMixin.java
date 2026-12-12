package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.Cells;

import net.minecraft.world.level.Level;
import net.minecraftforge.client.model.data.ModelDataManager;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Both RenderChunkRegion and Embeddium's WorldSlice delegate to their world's Forge manager. */
@Mixin(value = ModelDataManager.class, remap = false)
abstract class RenderRegionMixin implements Cells.RegionView {
    @Shadow @Final private Level level;

    public Level curvemeow$level() {
        return level;
    }
}
