package io.finty.curvemeow.client;

import io.finty.curvemeow.decoration.*;
import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.sync.*;

import net.minecraft.world.phys.*;

import java.util.*;

/** Adapts Minecraft hits, selection and commands to the local decal draft. */
final class DecalTool {
    static void click(EditSession session) {
        aim(session);
        if (session.volume() != null) session.volume().requireScan();
        session.paint.click();
        refresh(session);
    }

    static void back(EditSession session) {
        if (session.volume() != null) session.volume().requireScan();
        session.paint.back();
        refresh(session);
    }

    private static void refresh(EditSession session) {
        var draft = session.paint;
        var design =
                draft.first == null
                        ? null
                        : session.volume() != null && session.volume().remote() != null
                                ? session.volume().remote().design(draft.first.cell())
                                : WorldQueries.current(
                                        session.mc.level,
                                        session.target()
                                                .offset(WorldQueries.pos(draft.first.cell())));
        Map<V, Form> forms = new LinkedHashMap<>();
        if (session.volume() == null) forms.put(V.ZERO, session.current().shape());
        else forms.putAll(session.volume().forms(session.mc.level));
        draft.refresh(forms, design);
    }

    static void aim(EditSession session) {
        var draft = session.paint;
        draft.cursor = null;
        var mc = session.mc;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return;
        var pos = hit.getBlockPos();
        if (session.volume() == null
                ? !session.target().equals(pos)
                : !session.volume().box.contains(pos)) return;
        if (mc.level.getBlockState(pos).isAir()) return;
        var form = WorldQueries.current(mc.level, pos).shape();
        V offset = Coordinates.v(pos.subtract(session.target()));
        V eye =
                Coordinates.v(mc.gameRenderer.getMainCamera().getPosition())
                        .minus(Coordinates.v(pos));
        V ray = Coordinates.v(hit.getLocation()).minus(Coordinates.v(pos)).minus(eye).mul(1.01);
        double best = Double.POSITIVE_INFINITY;
        Tri seed = null;
        for (Tri t : form.mesh().triangles()) {
            double d = t.ray(eye, ray);
            if (d < best) {
                best = d;
                seed = t;
            }
        }
        if (seed == null) return;
        V p = eye.plus(ray.mul(best)).max(V.ZERO).min(V.ONE);
        V point = p;
        if (draft.mode == DecalDraft.Mode.POLYGON) {
            int axis =
                    Decal.dominant((draft.first == null ? seed : draft.first.triangle()).normal());
            int g = session.draft.grid();
            V snapped = p.mul(g).plus(V.ONE.mul(.5)).floor().mul(1.0 / g);
            // Lift the snapped planar coordinates back onto the actual surface.
            V n = V.AXES.get(axis),
                    start = snapped.minus(n.mul(snapped.get(axis) + 1)),
                    dir = n.mul(3);
            double distance = 2.0 / (g * g);
            for (Tri t : form.mesh().triangles()) {
                double d = t.ray(start, dir);
                if (!Double.isFinite(d)) continue;
                V q = start.plus(dir.mul(d));
                if (q.minus(p).sq() < distance && seed.normal().dot(t.normal()) > 0) {
                    distance = q.minus(p).sq();
                    point = q;
                }
            }
        }
        draft.cursor =
                new DecalDraft.Pick(
                        offset,
                        seed,
                        !form.mesh().solid() && seed.normal().dot(ray) > 0,
                        p.snap(),
                        point.snap().plus(offset));
    }

    static void commit(EditSession session) {

        if (session.volume() != null && !session.volume().current(session.mc.level))
            throw new Problem("edit.volume_stale");
        session.submit(
                new Wire.Request(
                        UUID.randomUUID(),
                        WorldQueries.dim(session.mc.level),
                        Action.DECAL,
                        session.volume() == null
                                ? List.of(session.original())
                                : session.volume().targets(session.mc.level),
                        session.volume() == null
                                ? DecalPatch.encode(session.paint.proposal())
                                : session.volume()
                                        .payload(DecalPatch.encode(session.paint.proposal()))));
    }
}
