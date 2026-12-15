package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.collision.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;

public final class Physics {
    public static boolean occupied(Level l, AABB a) {
        for (var o : Cells.of(l).near(a))
            if (o.hull().overlaps(Coordinates.box(a).move(o.origin().mul(-1)))) return true;
        return false;
    }

    public static Vec3 collide(Entity e, Vec3 move) {
        Level l = e.level();
        AABB body = e.getBoundingBox();
        double step = e.getStepHeight(), travel = move.horizontalDistance();
        AABB direct = body.expandTowards(move).inflate(.001, Math.max(.61, step + travel), .001);
        // Cover every horizontal direction for ordinary walking. Bound the extra margin
        // for long moves: the solver can always request another sweep along the actual path.
        double margin = Math.min(1, travel) + .001;
        AABB area = direct.minmax(body.inflate(margin, 0, margin));
        var cells = Cells.of(l);
        var obstacles = cells.near(area);
        if (obstacles.isEmpty()) return null;
        // A mesh beside, but outside, the original path must not replace vanilla movement.
        if (obstacles.stream()
                .noneMatch(o -> direct.intersects(new AABB(WorldQueries.pos(o.origin())))))
            return null;
        Motion scene =
                new Motion(
                        Coordinates.box(area),
                        collect(e, area, obstacles),
                        path -> {
                            AABB redirected =
                                    new AABB(Coordinates.mc(path.lo()), Coordinates.mc(path.hi()));
                            return collect(e, redirected, cells.near(redirected));
                        });
        var box = Coordinates.box(body);
        V wanted = Coordinates.v(move), result = scene.move(box, wanted, e.onGround());
        if (step > 0
                && e.onGround()
                && move.y <= 0
                && scene.canStep(box, wanted)
                && result.minus(wanted).sq() > 1e-12
                && Math.hypot(result.x(), result.z()) + 1e-7 < move.horizontalDistance()) {
            V up = scene.move(box, V.Y.mul(step), false);
            V across = scene.move(box.move(up), new V(move.x, 0, move.z), false);
            V down = scene.move(box.move(up.plus(across)), V.Y.mul(move.y - up.y()), false);
            if (Math.hypot(across.x(), across.z()) > Math.hypot(result.x(), result.z()) + 1e-7)
                result = up.plus(across).plus(down);
        }
        return Coordinates.mc(result);
    }

    private static Motion.Candidates collect(Entity e, AABB area, List<Motion.Obstacle> obstacles) {
        Level l = e.level();
        List<Hull.Box> fixed = new ArrayList<>();
        for (VoxelShape s : l.getCollisions(e, area))
            s.toAabbs().forEach(a -> fixed.add(Coordinates.box(a)));
        var border = l.getWorldBorder();
        if (border.isInsideCloseToBorder(e, area))
            border.getCollisionShape().toAabbs().forEach(a -> fixed.add(Coordinates.box(a)));
        return new Motion.Candidates(obstacles, fixed);
    }
}
