package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.editor.*;
import io.finty.curvemeow.geometry.*;

import java.util.*;

final class GridChecks {
    static void run() {
        Draft draft = new Draft();
        var grid = new SurfaceGrid();
        for (int resolution : new int[] {4, 8, 16, 2}) {
            ok(draft.grid() == resolution);
            var cube = grid.lines(Mesh.CUBE, resolution);
            ok(cube == grid.lines(Mesh.CUBE, resolution));
            near(
                    cube.stream().mapToDouble(e -> e.a().minus(e.b()).len()).sum(),
                    12 * (resolution - 1));
            var ramp = grid.lines(Mesh.RAMP, resolution);
            ok(ramp.size() == new HashSet<>(ramp).size());
            for (var e : ramp) for (V p : List.of(e.a(), e.b())) ok(p.y() <= p.x());
            ok(
                    ramp.stream()
                            .anyMatch(
                                    e ->
                                            e.a().y() == e.a().x()
                                                    && e.b().y() == e.b().x()
                                                    && e.a().x() != e.b().x()));
            draft.aim(V.ZERO);
            draft.move(0, 1, V.AXES);
            near(draft.cursor().x(), 1.0 / resolution);
            draft.clear();
            ok(draft.grid() == resolution);
            draft.changeGrid(1);
        }
        for (int resolution : new int[] {2, 16, 8, 4}) {
            draft.changeGrid(-1);
            ok(draft.grid() == resolution);
        }
        var f =
                Face.of(List.of(V.ZERO, V.X, new V(1, 0, 1), V.Z), true)
                        .with(8, new V(.5, .25, .5));
        var surface = Form.patch(List.of(f)).mesh();
        var curves = grid.lines(surface, 8);
        ok(curves.stream().anyMatch(e -> e.a().equals(f.point(8)) || e.b().equals(f.point(8))));
        System.out.println("GRID LINES PASS");
    }
}
