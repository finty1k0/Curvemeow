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
            if (o.hull().overlaps(Cells.box(a).move(o.origin().mul(-1)))) return true;
        return false;
    }

    public static Vec3 collide(Entity e, Vec3 move) {
        Level l = e.level();
        AABB body = e.getBoundingBox(),
                area =
                        body.expandTowards(move)
                                .inflate(
                                        .001,
                                        Math.max(
                                                .61, e.getStepHeight() + move.horizontalDistance()),
                                        .001);
        var obstacles = Cells.of(l).near(area);
        if (obstacles.isEmpty()) return null;
        List<Hull.Box> fixed = new ArrayList<>();
        for (VoxelShape s : l.getCollisions(e, area))
            s.toAabbs().forEach(a -> fixed.add(Cells.box(a)));
        var border = l.getWorldBorder();
        if (border.isInsideCloseToBorder(e, area))
            border.getCollisionShape().toAabbs().forEach(a -> fixed.add(Cells.box(a)));
        Motion scene = new Motion(obstacles, fixed);
        var box = Cells.box(body);
        V wanted = Cells.v(move), result = scene.move(box, wanted, e.onGround());
        double step = e.getStepHeight();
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
        return Cells.mc(result);
    }
}
