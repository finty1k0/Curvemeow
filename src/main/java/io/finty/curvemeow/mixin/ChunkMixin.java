package io.finty.curvemeow.mixin;

import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.server.WorldSync;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;

@Mixin(LevelChunk.class)
abstract class ChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void curvemeow$replace(
            BlockPos p, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> ret) {
        if (ret.getReturnValue() == null) return;
        var chunk = (LevelChunk) (Object) this;
        Cells.of(chunk.getLevel()).changed(p);
        if (ret.getReturnValue().getBlock() == state.getBlock()) return;
        if (!(chunk.getLevel() instanceof ServerLevel l) || !l.getServer().isSameThread()) return;
        if (WorldSync.staging(l, p)) return;
        var old = Cells.get(l, p);
        if (old != null || Cells.of(l).group(p) != null) {
            Cells.of(l).group(p, null);
            WorldSync.publish(l, Collections.singletonMap(p.immutable(), null));
        }
    }
}
