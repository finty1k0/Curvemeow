package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.editor.RegionPicker;
import io.finty.curvemeow.editor.RegionPicker.Part;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.*;

import java.util.*;

final class RegionChecks {
    static void run() {
        var origin = new V(-52, 67, 202);
        for (boolean curved : List.of(false, true)) {
            var face =
                    Face.of(
                            List.of(
                                    new V(.5, 0, 0),
                                    new V(.5, 1, 0),
                                    new V(.5, 1, 1),
                                    new V(.5, 0, 1)),
                            curved);
            if (curved) face = face.with(8, new V(.625, .5, .5));
            var patch = Form.patch(List.of(face));
            var choices = Surgery.choices(Design.CUBE.shape(), patch, false);
            var parts =
                    List.of(
                            new Part(1, origin, choices.get(1).region()),
                            new Part(0, origin, choices.get(0).region()));
            for (int sign : new int[] {-1, 1}) {
                var eye = origin.plus(new V(.5 + sign * 2, .5, .5));
                V ray = V.X.mul(-4 * sign);
                int hit = RegionPicker.nearest(parts, eye, ray);
                V near = new V(.5 + sign * .25, .5, .5), far = new V(.5 - sign * .25, .5, .5);
                ok(hit >= 0 && choices.get(hit).region().contains(near));
                var replay =
                        Design.CUBE
                                .replay(
                                        List.of(
                                                new Design.Step(
                                                        false, patch, choices.get(hit).seed())))
                                .shape()
                                .mesh();
                ok(!replay.contains(near) && replay.contains(far));
                ok(RegionPicker.nearest(parts, eye, ray.mul(.25)) == -1);
                ok(RegionPicker.nearest(parts, eye.plus(V.Y), ray) == -1);
                ok(RegionPicker.nearest(parts, eye, ray.mul(-1)) == -1);
            }
        }
        var left = new Part(0, origin, Mesh.CUBE);
        var right = new Part(1, origin.plus(V.X), Mesh.CUBE);
        ok(
                RegionPicker.nearest(
                                List.of(right, left), origin.plus(new V(-2, .5, .5)), V.X.mul(6))
                        == 0);
        ok(
                RegionPicker.nearest(
                                List.of(left, right), origin.plus(new V(4, .5, .5)), V.X.mul(-6))
                        == 1);
        System.out.println("NEAREST REGION PASS");
    }
}
