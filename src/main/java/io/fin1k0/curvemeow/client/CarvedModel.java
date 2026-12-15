package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Materials;
import io.fin1k0.curvemeow.geometry.*;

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
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(
        modid = "curvemeow",
        bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT)
public final class CarvedModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<Mesh> SHAPE = new ModelProperty<>();
    private final Map<Mesh, List<BakedQuad>> cache =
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
        return cell == null ? original : original.derive().with(SHAPE, cell.mesh()).build();
    }

    @Override
    public List<BakedQuad> getQuads(
            BlockState s, Direction side, RandomSource random, ModelData data, RenderType type) {
        Mesh mesh = data.get(SHAPE);
        if (mesh == null) return super.getQuads(s, side, random, data, type);
        return side == null ? cache.computeIfAbsent(mesh, this::build) : List.of();
    }

    private List<BakedQuad> build(Mesh m) {
        List<BakedQuad> list = new ArrayList<>();
        Map<V, List<V>> adjacent = new HashMap<>();
        for (Tri t : m.triangles()) {
            V normal = t.normal();
            for (V p : t.points()) adjacent.computeIfAbsent(p, k -> new ArrayList<>()).add(normal);
        }
        for (int i = 0; i < m.triangles().size(); i++) {
            Tri t = m.triangles().get(i);
            boolean last = i == m.triangles().size() - 1;
            emit(t, list, adjacent, 1, last && m.solid());
            if (!m.solid()) emit(t.flip(), list, adjacent, -1, last);
        }
        return List.copyOf(list);
    }

    private void emit(
            Tri t, List<BakedQuad> list, Map<V, List<V>> adjacent, int sign, boolean last) {
        var builder = new QuadBakingVertexConsumer(q -> list.add(new SurfaceQuad(q, last)));
        V n = t.normal();
        Direction side = Direction.getNearest(n.x(), n.y(), n.z());
        var sprite = getParticleIcon(ModelData.EMPTY);
        builder.setDirection(side);
        builder.setShade(true);
        builder.setHasAmbientOcclusion(true);
        builder.setTintIndex(-1);
        builder.setSprite(sprite);
        // Embeddium may rotate a quad by one vertex for AO. Oculus derives tangents from
        // the first three vertices, so both ABC and BCA must remain non-degenerate.
        for (V p : List.of(t.a(), t.b(), t.c(), t.a())) {
            double u =
                    switch (side) {
                        case NORTH -> 1 - p.x();
                        case WEST -> p.z();
                        case EAST -> 1 - p.z();
                        default -> p.x();
                    };
            double v =
                    switch (side) {
                        case UP -> p.z();
                        case DOWN -> 1 - p.z();
                        default -> 1 - p.y();
                    };
            // Average only the smooth fan. Keep sharp corners and the rear of sheets independent.
            V sum = V.ZERO;
            for (V other : adjacent.get(p)) if (sign * n.dot(other) > .94) sum = sum.plus(other);
            V smooth = sum.sq() == 0 ? n : sum.unit().mul(sign);
            builder.vertex(p.x(), p.y(), p.z())
                    .color(255, 255, 255, 255)
                    .uv(sprite.getU(16 * u), sprite.getV(16 * v))
                    .uv2(0, 0)
                    .normal((float) smooth.x(), (float) smooth.y(), (float) smooth.z())
                    .endVertex();
        }
    }
}
