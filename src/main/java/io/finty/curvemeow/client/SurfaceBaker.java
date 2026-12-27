package io.finty.curvemeow.client;

import io.finty.curvemeow.decoration.*;
import io.finty.curvemeow.forge.Materials;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.render.SectionMesh;
import io.finty.curvemeow.templates.Design;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;

import java.util.*;

final class SurfaceBaker {
    private record Ink(TextureAtlasSprite sprite, int rgb) {}

    private final Map<String, Ink> palette = new HashMap<>();
    private final Map<V, List<V>> adjacent = new HashMap<>();
    private final List<BakedQuad> list = new ArrayList<>();
    private final Ink base;

    SurfaceBaker(TextureAtlasSprite sprite) {
        base = new Ink(sprite, 0xffffff);
    }

    private Ink ink(String id) {
        var mc = Minecraft.getInstance();
        if (id.startsWith("#"))
            return new Ink(
                    mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                            .apply(
                                    ResourceLocation.fromNamespaceAndPath(
                                            "curvemeow", "block/decal_white")),
                    Integer.parseInt(id.substring(1), 16));
        try {
            var state = Materials.decalBlock(id).defaultBlockState();
            return new Ink(
                    mc.getBlockRenderer()
                            .getBlockModel(state)
                            .getParticleIcon(net.minecraftforge.client.model.data.ModelData.EMPTY),
                    0xffffff);
        } catch (io.finty.curvemeow.diagnostic.Problem missing) {
            // A mod supplying a saved material was removed.
            return base;
        }
    }

    List<BakedQuad> build(Design design) {
        Mesh m = design.shape().mesh();
        for (Tri t : m.triangles()) {
            V normal = t.normal();
            for (V p : t.points()) adjacent.computeIfAbsent(p, k -> new ArrayList<>()).add(normal);
        }
        if (design.decals().isEmpty()) {
            for (int i = 0; i < m.triangles().size(); i++) {
                Tri t = m.triangles().get(i);
                boolean last = i == m.triangles().size() - 1;
                emit(t, t, false, base, last && m.solid());
                if (!m.solid()) emit(t, t.flip(), true, base, last);
            }
        } else {
            var parts = SurfacePartition.bake(design.shape(), design.decals());
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                Ink color =
                        part.paint() == null
                                ? base
                                : palette.computeIfAbsent(
                                        part.paint().style().material(), this::ink);
                emit(
                        part.source(),
                        part.back() ? part.triangle().flip() : part.triangle(),
                        part.back(),
                        color,
                        i + 1 == parts.size());
            }
        }
        return List.copyOf(list);
    }

    List<BakedQuad> build(SectionMesh.Span span) {
        V offset = span.offset();
        var tris = span.triangles();
        for (int i = 0; i < tris.size(); i++) {
            var face = tris.get(i);
            var color =
                    face.paint() == null ? base : palette.computeIfAbsent(face.paint(), this::ink);
            var t =
                    new Tri(
                            face.a().position().minus(offset),
                            face.b().position().minus(offset),
                            face.c().position().minus(offset));
            emit(t, t, false, color, i + 1 == tris.size(), face);
        }
        return List.copyOf(list);
    }

    private V smooth(V p, V n) {
        V sum = V.ZERO;
        for (V other : adjacent.get(p)) if (n.dot(other) > .94) sum = sum.plus(other);
        return sum.sq() == 0 ? n : sum.unit();
    }

    // Interpolate the original fan normals, independent of how many cuts a decal introduces.
    private V normal(Tri t, V p) {
        V n = t.normal();
        if (p.equals(t.a()) || p.equals(t.b()) || p.equals(t.c())) return smooth(p, n);
        V e = t.b().minus(t.a()), f = t.c().minus(t.a()), q = p.minus(t.a()), cross = t.cross();
        double u = q.cross(f).dot(cross) / cross.sq(), v = e.cross(q).dot(cross) / cross.sq();
        return smooth(t.a(), n)
                .mul(1 - u - v)
                .plus(smooth(t.b(), n).mul(u))
                .plus(smooth(t.c(), n).mul(v))
                .unit();
    }

    private void emit(Tri source, Tri t, boolean back, Ink ink, boolean last) {
        emit(source, t, back, ink, last, null);
    }

    private void emit(
            Tri source, Tri t, boolean back, Ink ink, boolean last, SectionMesh.Triangle prepared) {
        int sign = back ? -1 : 1, rgb = ink.rgb();
        var builder = new QuadBakingVertexConsumer(q -> list.add(new SurfaceQuad(q, last)));
        V n = source.normal().mul(sign);
        Direction side = Direction.getNearest(n.x(), n.y(), n.z());
        var sprite = ink.sprite();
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
            V smooth =
                    prepared == null
                            ? normal(source, p).mul(sign)
                            : p == t.a()
                                    ? prepared.a().normal()
                                    : p == t.b() ? prepared.b().normal() : prepared.c().normal();
            builder.vertex(p.x(), p.y(), p.z())
                    .color(rgb >> 16, (rgb >> 8) & 255, rgb & 255, 255)
                    .uv(sprite.getU(16 * u), sprite.getV(16 * v))
                    .uv2(0, 0)
                    .normal((float) smooth.x(), (float) smooth.y(), (float) smooth.z())
                    .endVertex();
        }
    }
}
