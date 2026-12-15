package io.fin1k0.curvemeow.client;

import com.mojang.blaze3d.vertex.*;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Coordinates;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class Outline {
    private static final Map<Mesh, List<Mesh.Edge>> CACHE = new WeakHashMap<>();

    public static List<Mesh.Edge> features(Mesh mesh) {
        return CACHE.computeIfAbsent(
                mesh,
                m -> {
                    Map<Mesh.Edge, V> seen = new HashMap<>();
                    Set<Mesh.Edge> edges = new LinkedHashSet<>();
                    for (Tri t : m.triangles())
                        for (var e : Mesh.edges(t)) {
                            var key = e.key();
                            V last = seen.put(key, t.normal());
                            if (last != null && Math.abs(last.dot(t.normal())) > .975)
                                edges.remove(key);
                            else edges.add(key);
                        }
                    return List.copyOf(edges);
                });
    }

    @SubscribeEvent
    public static void highlight(RenderHighlightEvent.Block event) {
        var p = event.getTarget().getBlockPos();
        var cell = Cells.get(Minecraft.getInstance().level, p);
        if (cell == null) return;
        event.setCanceled(true);
        PoseStack stack = event.getPoseStack();
        var buffer = event.getMultiBufferSource().getBuffer(RenderType.lines());
        V origin = Coordinates.v(p).minus(Coordinates.v(event.getCamera().getPosition()));
        for (var e : features(cell.mesh()))
            line(stack.last(), buffer, origin.plus(e.a()), origin.plus(e.b()), 0x99102229);
    }

    static void line(PoseStack.Pose pose, VertexConsumer out, V a, V b, int color) {
        if (a.equals(b)) return;
        V n = b.minus(a).unit();
        for (V p : List.of(a, b))
            out.vertex(pose.pose(), (float) p.x(), (float) p.y(), (float) p.z())
                    .color(color)
                    .normal(pose.normal(), (float) n.x(), (float) n.y(), (float) n.z())
                    .endVertex();
    }
}
