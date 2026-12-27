package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.geometry.*;

import java.util.*;

final class BodyChecks {
    static void run() {
        V origin = new V(-2, 2, 1);
        Body full = Body.box(origin, origin.plus(V.ONE.mul(3)));
        V x = origin.plus(V.X.mul(2)), y = origin.plus(V.Y.mul(2)), z = origin.plus(V.Z.mul(2));
        V seed = origin.plus(V.ONE.mul(.25));
        var patch = List.of(Face.of(List.of(x, y, z), false));
        Body cut = full.edit(false, patch, seed);
        near(cut.volume(), 27 - 8. / 6);
        var restored =
                cut.edit(
                        true,
                        List.of(
                                Face.of(List.of(origin, x, y), false),
                                Face.of(List.of(origin, y, z), false),
                                Face.of(List.of(origin, z, x), false)),
                        seed);
        near(restored.volume(), 27);
        near(restored.edit(false, patch, seed).volume(), cut.volume());
        var block = Body.box(V.ZERO, V.ONE.mul(3));
        var cavity = Body.box(V.ONE.mul(.5), V.ONE.mul(1.5));
        var hollow =
                block.edit(
                        false,
                        cavity.triangles().stream()
                                .map(tri -> Face.of(tri.points(), false))
                                .toList(),
                        V.ONE);
        near(hollow.volume(), 26);
        var slice =
                List.of(
                        Face.of(
                                List.of(
                                        new V(0, 2, 0),
                                        new V(0, 2, 3),
                                        new V(3, 2, 3),
                                        new V(3, 2, 0)),
                                false));
        // Removing the lower side removes its cavity wall too.
        var top = hollow.edit(false, slice, new V(2, 1, 1));
        near(top.volume(), 9);
        ok(!top.contains(V.ONE));
        near(hollow.edit(false, slice, new V(1, 2.5, 1)).volume(), 17);
        reject(() -> hollow.edit(false, slice, V.ONE));
        reject(() -> new Mesh(cut.triangles(), true, 0));
        reject(() -> full.edit(false, patch, x));
        reject(() -> full.edit(false, patch, V.ZERO));
        reject(() -> new Body(full.triangles().subList(1, 12)));
    }

    static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError();
        } catch (IllegalArgumentException expected) {
        }
    }
}
