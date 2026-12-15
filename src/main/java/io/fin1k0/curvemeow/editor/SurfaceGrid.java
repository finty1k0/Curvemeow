package io.fin1k0.curvemeow.editor;

import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Slice the selected surface with the same local X/Y/Z planes used for snapping. */
public final class SurfaceGrid {
    private Mesh previous;
    private int divisions;
    private List<Mesh.Edge> lines;

    public List<Mesh.Edge> lines(Mesh mesh, int grid) {
        if (mesh == previous && divisions == grid) return lines;
        Set<Mesh.Edge> result = new LinkedHashSet<>();
        for (Tri tri : mesh.triangles()) {
            V lo = tri.a().min(tri.b()).min(tri.c()), hi = tri.a().max(tri.b()).max(tri.c());
            var edges = Mesh.edges(tri);
            for (int axis = 0; axis < 3; axis++) {
                if (lo.get(axis) == hi.get(axis)) continue;
                int first = Math.max(1, (int) Math.ceil(lo.get(axis) * grid));
                int last = Math.min(grid - 1, (int) Math.floor(hi.get(axis) * grid));
                for (int j = first; j <= last; j++) slice(edges, axis, (double) j / grid, result);
            }
        }
        previous = mesh;
        divisions = grid;
        lines = List.copyOf(result);
        return lines;
    }

    private static void slice(List<Mesh.Edge> edges, int axis, double plane, Set<Mesh.Edge> out) {
        V start = null;
        for (var edge : edges) {
            V a = edge.a(), b = edge.b();
            double d = a.get(axis) - plane, e = b.get(axis) - plane;
            V hit;
            if (d == 0) hit = a;
            else if (d * e < 0) hit = a.plus(b.minus(a).mul(d / (d - e))).snap();
            else continue;
            if (start == null) start = hit;
            else if (!start.equals(hit)) {
                out.add(new Mesh.Edge(start, hit).key());
                return;
            }
        }
    }
}
