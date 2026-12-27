package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.geometry.*;

import java.util.*;

final class QuadChecks {
    static void pick(Draft draft, V p) {
        draft.aim(p);
        draft.select();
    }

    static void permutations(List<V> expected, boolean curved) {
        var canonical = new HashSet<Face>();
        for (int a = 0; a < 4; a++)
            for (int b = 0; b < 4; b++)
                for (int c = 0; c < 4; c++) {
                    if (a == b || a == c || b == c) continue;
                    var d = new Draft();
                    if (d.curved() != curved) d.toggleCurve();
                    for (int i : List.of(a, b, c, 6 - a - b - c)) pick(d, expected.get(i));
                    canonical.add(d.active());
                    for (int i = 0; i < 4; i++) {
                        int left = expected.indexOf(d.active().point(i)),
                                right = expected.indexOf(d.active().point((i + 1) % 4));
                        ok(Math.abs(left - right) % 2 == 1);
                    }
                    if (!curved) {
                        Face before = d.active();
                        d.toggleCurve();
                        d.toggleCurve();
                        ok(d.active().equals(before));
                    }
                    d.back();
                    ok(
                            d.points()
                                    .equals(
                                            List.of(
                                                    expected.get(a),
                                                    expected.get(b),
                                                    expected.get(c))));
                }
        ok(canonical.size() == 1);
    }

    static void run() {
        var ramp = List.of(V.ZERO, V.Z, V.ONE, new V(1, 1, 0));
        permutations(ramp, false);
        permutations(List.of(V.ZERO, V.Y, new V(0, 1, .75), V.Z), false);
        permutations(List.of(V.X, V.ONE, new V(-2, 1, 1), new V(-2, 0, 0)), false);
        permutations(List.of(V.ZERO, V.X, new V(1, .5, 1), V.Z), true);
        var d = new Draft();
        pick(d, V.ZERO);
        pick(d, V.X);
        pick(d, V.Y);
        BodyChecks.reject(() -> pick(d, V.ONE));
        BodyChecks.reject(() -> pick(d, V.X));
        BodyChecks.reject(() -> pick(d, new V(.25, .25, 0)));
        BodyChecks.reject(() -> pick(d, V.X.mul(.5)));
        ok(d.active() == null && d.points().size() == 3);
        d.clear();
        if (!d.curved()) d.toggleCurve();
        var midpoint = new V(.5, .25, 0);
        d.reopen(Face.of(List.of(V.ZERO, V.X, V.Y), true).with(3, midpoint));
        d.select();
        d.pen(4);
        for (V p : List.of(V.ONE, V.ZERO, V.X, new V(0, 1, 1))) pick(d, p);
        int i = d.active().nodes().indexOf(V.X);
        ok(
                d.active().point((i + 1) % 4).equals(V.ZERO)
                        && d.active().point(i + 4).equals(midpoint));
        System.out.println("QUAD ORDER PASS");
    }
}
