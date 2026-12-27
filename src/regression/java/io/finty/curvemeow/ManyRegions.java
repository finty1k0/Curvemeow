package io.finty.curvemeow;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.*;

import java.util.*;

final class ManyRegions {
    static Face slice(V a, V b) {
        return Face.of(List.of(a, b, b.plus(V.Z), a.plus(V.Z)), false);
    }

    static void near(double a, double b) {
        if (Math.abs(a - b) > 1e-6) throw new AssertionError(a + " != " + b);
    }

    static List<Body.Choice> cut(Body base, List<Face> faces, int count) {
        var options = base.choices(false, faces);
        assert options.size() == count : options.size();
        near(options.stream().mapToDouble(c -> c.region().volume()).sum(), base.volume());
        for (var choice : options) {
            near(choice.result().volume() + choice.region().volume(), base.volume());
            assert !choice.result().contains(choice.seed());
            assert choice.region().contains(choice.seed());
            for (var other : options)
                if (choice != other) assert choice.result().contains(other.seed());
        }
        return options;
    }

    private static void refillWedges() {
        V size = new V(2, 1, 1), right = new V(2, 1, 0);
        Body full = Body.box(V.ZERO, size);
        for (int k = 1; k < 16; k++) {
            V bottom = new V(k / 8.0, 0, 0);
            Body removed =
                    full.edit(
                            false,
                            List.of(slice(V.Y, bottom), slice(bottom, right)),
                            new V(1, .9375, .5));
            var saved = Assembly.join(size, BodyPartition.split(removed));
            var patch =
                    List.of(
                            slice(V.Y, right),
                            Face.of(List.of(bottom, right, V.Y), false),
                            Face.of(
                                    List.of(bottom.plus(V.Z), V.Y.plus(V.Z), right.plus(V.Z)),
                                    false));
            var added = saved.choices(true, patch);
            assert added.size() == 1;
            near(added.get(0).result().volume(), 2);
            assert BodyPartition.split(added.get(0).result()).values().stream()
                    .allMatch(m -> m == Mesh.CUBE);
        }
        System.out.println("WEDGE REFILL PASS 15");
    }

    static void run() {
        refillWedges();
        var size = new V(2, 1, 1);
        var base = Body.box(V.ZERO, size);
        V apex = new V(1.5, 0, 0);
        var v = List.of(slice(V.Y, apex), slice(apex, new V(2, 1, 0)));
        var choices = cut(base, v, 3);
        for (double volume : new double[] {.25, .75, 1})
            assert choices.stream().anyMatch(o -> Math.abs(o.region().volume() - volume) < 1e-6);
        for (var o : choices) {
            var cells = BodyPartition.split(o.result());
            near(Assembly.join(size, cells).volume(), o.result().volume());
        }
        var left = slice(new V(.25, 0, 0), new V(.25, 1, 0));
        var right = slice(new V(.75, 0, 0), new V(.75, 1, 0));
        var cube = Body.box(V.ZERO, V.ONE);
        cut(cube, List.of(left, right), 3);
        var dangling = slice(new V(.75, .125, 0), new V(.75, 1, 0));
        cut(cube, List.of(left, dangling), 2);
        var center = new V(.5, .5, 0);
        cut(
                cube,
                List.of(slice(V.ZERO, center), slice(center, V.X), slice(center, new V(.5, 1, 0))),
                3);
        cut(
                cube,
                List.of(
                        slice(V.ZERO, center),
                        slice(center, V.X),
                        slice(center, new V(.5, .875, 0))),
                2);
        Face along = slice(new V(.5, 0, 0), new V(.5, 1, 0));
        Face across = slice(new V(0, .5, 0), new V(1, .5, 0));
        for (var o : cut(cube, List.of(along, across), 4)) near(o.region().volume(), .25);
        double[] positions = {.125, .25, .5, .75};
        for (double x : positions)
            for (double y : positions)
                for (double z : positions) {
                    Face a = slice(new V(x, 0, 0), new V(x, 1, 0));
                    Face b = slice(new V(0, y, 0), new V(1, y, 0));
                    Face c =
                            Face.of(
                                    List.of(
                                            new V(0, 0, z),
                                            new V(1, 0, z),
                                            new V(1, 1, z),
                                            new V(0, 1, z)),
                                    false);
                    for (var o : cut(cube, List.of(a, b, c), 8)) {
                        var seed = o.seed();
                        near(
                                o.region().volume(),
                                (seed.x() < x ? x : 1 - x)
                                        * (seed.y() < y ? y : 1 - y)
                                        * (seed.z() < z ? z : 1 - z));
                    }
                }
        System.out.println("THREE PLANES PASS 64");
        cut(cube, List.of(along, slice(new V(0, .5, 0), center)), 3);
        cut(cube, List.of(along, slice(new V(0, .5, 0), new V(.5 - 1.0 / V.S, .5, 0))), 2);
        cut(cube, List.of(along, slice(new V(.125, .5, 0), center)), 2);
        cut(cube, List.of(left, right, across), 6);
        cut(cube, List.of(slice(V.ZERO, new V(1, 1, 0)), slice(V.Y, V.X)), 4);
        var half = Body.box(V.ZERO, new V(1, .5, 1));
        var joined = new ArrayList<Face>();
        V foot = V.Y.mul(.5);
        joined.add(slice(foot, V.Y));
        joined.add(slice(V.Y, V.Y.plus(V.X)));
        joined.add(slice(V.Y.plus(V.X), foot.plus(V.X)));
        for (V z : List.of(V.ZERO, V.Z))
            joined.add(
                    Face.of(
                            List.of(
                                    foot.plus(z),
                                    V.Y.plus(z),
                                    V.Y.plus(z).plus(V.X),
                                    foot.plus(z).plus(V.X)),
                            false));
        joined.add(slice(center, new V(.5, .875, 0)));
        var merged = half.choices(true, joined);
        assert merged.size() == 1;
        near(merged.get(0).region().volume(), .5);
        joined.set(5, slice(center, new V(.5, 1, 0)));
        var adjacent = half.choices(true, joined);
        assert adjacent.size() == 2 : adjacent.size();
        for (var choice : adjacent) near(choice.region().volume(), .25);

        var fills = new ArrayList<Face>();
        for (double x : new double[] {0, .75}) {
            V a = new V(x, .5, 0), b = a.plus(V.X.mul(.25));
            V h = V.Y.mul(.25);
            fills.add(slice(a, a.plus(h)));
            fills.add(slice(a.plus(h), b.plus(h)));
            fills.add(slice(b.plus(h), b));
            for (var z : List.of(V.ZERO, V.Z))
                fills.add(
                        Face.of(
                                List.of(a.plus(z), b.plus(z), b.plus(z).plus(h), a.plus(z).plus(h)),
                                false));
        }
        var additions = half.choices(true, fills);
        assert additions.size() == 2 : additions.size();
        for (var choice : additions) near(choice.result().volume(), .5625);
        fills.remove(fills.size() - 1);
        assert half.choices(true, fills).size() == 1;
        System.out.println("MULTI REGION PASS");
    }
}
