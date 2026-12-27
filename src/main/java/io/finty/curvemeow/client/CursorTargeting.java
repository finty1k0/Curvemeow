package io.finty.curvemeow.client;

import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.forge.Materials;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.geometry.V;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

/** Convert world hits and camera-relative key motion into local draft coordinates. */
final class CursorTargeting {
    static void update(EditSession session) {
        session.hover(null);
        if (session.mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = hit.getBlockPos();
            if (Materials.allowed(session.mc.level.getBlockState(p).getBlock())) session.hover(p);
            if (session.firstCorner() != null
                    || session.draft.locked()
                    || session.draft.node() >= 0
                    || session.draft.active() != null) return;
            if (session.hover() != null
                    && (session.target() == null
                            || session.volume() != null && session.volume().box.contains(p)
                            || session.volume() == null && session.target().equals(p))) {
                V origin = Coordinates.v(p),
                        eye =
                                Coordinates.v(session.mc.gameRenderer.getMainCamera().getPosition())
                                        .minus(origin);
                V point = Coordinates.v(hit.getLocation()).minus(origin);
                double radius = 16 * point.minus(eye).len() / session.mc.getWindow().getHeight();
                V snap =
                        Draft.snap(
                                point,
                                eye,
                                session.draft.grid(),
                                WorldQueries.current(session.mc.level, p).shape().mesh(),
                                false,
                                radius);
                session.draft.aim(
                        snap == null
                                ? null
                                : snap.plus(origin)
                                        .minus(
                                                Coordinates.v(
                                                        session.target() == null
                                                                ? p
                                                                : session.target())));
                return;
            }
        }
        if (!session.draft.locked() && session.draft.node() < 0 && session.draft.active() == null)
            session.draft.aim(session.volume() == null ? null : boxCursor(session));
    }

    // After a cut an entire cell can be air. Its outer corners are still usable for filling.
    private static V boxCursor(EditSession session) {
        var camera = session.mc.gameRenderer.getMainCamera();
        Vec3 start = camera.getPosition(),
                end = start.add(Coordinates.mc(Coordinates.v(camera.getLookVector()).mul(12)));
        var box = session.volume().box;
        if (box.path() != null) {
            // Intersect only selected cells, even when a cut left them empty.
            Vec3 nearest = null;
            double best =
                    session.mc.hitResult != null
                                    && session.mc.hitResult.getType() != HitResult.Type.MISS
                            ? start.distanceToSqr(session.mc.hitResult.getLocation()) + 1e-6
                            : 145;
            var delta = end.subtract(start);
            var seen = new java.util.HashSet<BlockPos>();
            for (int i = 0; i <= 48; i++) {
                var center = BlockPos.containing(start.add(delta.scale(i / 48.0)));
                for (var p :
                        BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
                    if (!box.contains(p) || !seen.add(p.immutable())) continue;
                    var hit = new AABB(p).clip(start, end);
                    if (hit.isPresent() && start.distanceToSqr(hit.get()) < best) {
                        nearest = hit.get();
                        best = start.distanceToSqr(nearest);
                    }
                }
            }
            if (nearest == null) return null;
            V point = Coordinates.v(nearest).minus(Coordinates.v(box.min()));
            int grid = session.draft.grid();
            return point.mul(grid)
                    .plus(V.ONE.mul(.5))
                    .floor()
                    .mul(1.0 / grid)
                    .max(V.ZERO)
                    .min(box.size());
        }
        var hit =
                new AABB(
                                Vec3.atLowerCornerOf(box.min()),
                                Vec3.atLowerCornerOf(box.max().offset(1, 1, 1)))
                        .clip(start, end);
        if (hit.isEmpty()
                || session.mc.hitResult != null
                        && session.mc.hitResult.getType() != HitResult.Type.MISS
                        && start.distanceToSqr(session.mc.hitResult.getLocation()) + 1e-6
                                < start.distanceToSqr(hit.get())) return null;
        V p = Coordinates.v(hit.get()).minus(Coordinates.v(box.min()));
        int g = session.draft.grid();
        return p.mul(g).plus(V.ONE.mul(.5)).floor().mul(1.0 / g).max(V.ZERO).min(box.size());
    }

    static void move(EditSession session, int axis, int sign) {
        session.lock();
        var cam = session.mc.gameRenderer.getMainCamera();
        session.draft.move(
                axis,
                sign,
                Draft.directions(
                        Coordinates.v(cam.getLeftVector()).mul(-1),
                        Coordinates.v(cam.getUpVector()),
                        Coordinates.v(cam.getLookVector())));
    }
}
