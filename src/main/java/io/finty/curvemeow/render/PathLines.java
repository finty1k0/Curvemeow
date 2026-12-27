package io.finty.curvemeow.render;

import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.forge.PathSelection;
import io.finty.curvemeow.geometry.V;

import net.minecraft.core.BlockPos;

import java.util.function.BiConsumer;

/** Outline guides in double precision. Exact selection membership is shown by the local grid. */
public final class PathLines {
    private PathLines() {}

    public static V center(BlockPos p) {
        return Coordinates.v(p).plus(V.ONE.mul(.5));
    }

    public static void segment(V a, V b, PathSelection.Profile profile, BiConsumer<V, V> line) {
        V step = b.minus(a);
        if (step.sq() == 0) return;
        V left = new V(step.z(), 0, -step.x());
        if (left.sq() == 0) left = V.X;
        else left = left.unit();
        boolean tube = profile.shape() == PathSelection.Shape.TUBE;
        var up = tube ? step.unit().cross(left).unit() : V.Y;
        int sides = tube ? 12 : 4;
        V prev = null;
        for (int i = 0; i <= sides; i++) {
            double angle = 2 * Math.PI * (i % sides) / sides;
            var offset =
                    tube
                            ? left.mul(Math.cos(angle) * (profile.radius() + .5))
                                    .plus(up.mul(Math.sin(angle) * (profile.radius() + .5)))
                            : left.mul(
                                            (i == 1 || i == 2)
                                                    ? -profile.right() - .5
                                                    : profile.left() + .5)
                                    .plus(
                                            up.mul(
                                                    (i == 2 || i == 3)
                                                            ? -profile.below() - .5
                                                            : profile.above() + .5));
            if (prev != null) {
                line.accept(a.plus(prev), a.plus(offset));
                line.accept(b.plus(prev), b.plus(offset));
            }
            if (i < sides && (!tube || i % 3 == 0)) line.accept(a.plus(offset), b.plus(offset));
            prev = offset;
        }
    }
}
