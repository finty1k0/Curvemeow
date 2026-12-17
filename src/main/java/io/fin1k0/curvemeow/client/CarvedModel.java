package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Materials;
import io.fin1k0.curvemeow.templates.Design;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(
        modid = "curvemeow",
        bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT)
public final class CarvedModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<Design> SHAPE = new ModelProperty<>();
    private final Map<io.fin1k0.curvemeow.geometry.Mesh, List<BakedQuad>> plain =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Design, List<BakedQuad>> painted =
            Collections.synchronizedMap(new WeakHashMap<>());

    private CarvedModel(BakedModel base) {
        super(base);
    }

    @SubscribeEvent
    public static void bake(ModelEvent.ModifyBakingResult event) {
        for (Block b : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!Materials.eligible(b)) continue;
            var key =
                    net.minecraft.client.renderer.block.BlockModelShaper.stateToModelLocation(
                            b.defaultBlockState());
            event.getModels().computeIfPresent(key, (id, model) -> new CarvedModel(model));
        }
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter l, BlockPos p, BlockState s, ModelData data) {
        var cell = Cells.matching(l, p, s);
        var original = super.getModelData(l, p, s, data);
        return cell == null ? original : original.derive().with(SHAPE, cell.design()).build();
    }

    @Override
    public List<BakedQuad> getQuads(
            BlockState s, Direction side, RandomSource random, ModelData data, RenderType type) {
        Design design = data.get(SHAPE);
        if (design == null) return super.getQuads(s, side, random, data, type);
        if (side != null) return List.of();
        if (design.decals().isEmpty())
            return plain.computeIfAbsent(design.shape().mesh(), key -> build(design));
        return painted.computeIfAbsent(design, this::build);
    }

    private List<BakedQuad> build(Design design) {
        return new SurfaceBaker(getParticleIcon(ModelData.EMPTY)).build(design);
    }
}
