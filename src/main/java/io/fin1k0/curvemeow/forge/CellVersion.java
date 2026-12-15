package io.fin1k0.curvemeow.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.*;

/** Identity of one cell in a loaded chunk, independent of network serialization. */
public record CellVersion(BlockPos pos, long epoch, long revision, String block) {
    public CellVersion {
        pos = pos.immutable();
    }

    public static CellVersion at(Level level, BlockPos pos) {
        Cells cells = Cells.of(level);
        return new CellVersion(
                pos.immutable(),
                cells.epoch(ChunkPos.asLong(pos)),
                cells.revision(pos),
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
    }
}
