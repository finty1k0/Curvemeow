package io.fin1k0.curvemeow.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

public final class Materials {
    private Materials() {}

    /** A decal samples the default block model's particle sprite, never its behavior. */
    public static Block decalBlock(String id) {
        var key = net.minecraft.resources.ResourceLocation.tryParse(id);
        var block =
                key == null ? null : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(key);
        if (block == null
                || !block.defaultBlockState().canOcclude()
                || block.defaultBlockState().getRenderShape() != RenderShape.MODEL
                || !block.defaultBlockState().getFluidState().isEmpty())
            throw new io.fin1k0.curvemeow.diagnostic.Problem("decal.material");
        return block;
    }

    private static final net.minecraft.tags.TagKey<Block> EXTRA =
            net.minecraft.tags.BlockTags.create(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                            "curvemeow", "extra_materials"));

    static boolean candidate(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.OAK_PLANKS) || state.is(EXTRA);
    }

    /** Stable, single-state opaque cubes only. The data pack tag is synchronized by Minecraft. */
    public static boolean eligible(Block b) {
        BlockState s = b.defaultBlockState();
        return b.getStateDefinition().getPossibleStates().size() == 1
                && !(b instanceof FallingBlock)
                && !s.hasBlockEntity()
                && s.getFluidState().isEmpty()
                && s.canOcclude()
                && s.getRenderShape() == RenderShape.MODEL
                && s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    public static boolean allowed(Block b) {
        return b == Blocks.STONE
                || b == Blocks.OAK_PLANKS
                || b.defaultBlockState().is(EXTRA) && eligible(b);
    }
}
