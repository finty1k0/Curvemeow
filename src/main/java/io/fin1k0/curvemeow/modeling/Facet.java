package io.fin1k0.curvemeow.modeling;

import static io.fin1k0.curvemeow.modeling.Grid.*;

import io.fin1k0.curvemeow.geometry.V;

import java.util.*;

/** Maximal greedy rectangles on the exposed voxel shell. Id order is deterministic. */
public record Facet(int axis, int sign, V lo, V hi) {
    public boolean contains(V p) {
        return p.min(lo).equals(lo) && p.max(hi).equals(hi);
    }

    public static List<Facet> shell(Set<V> voxels, double grid) {
        List<Facet> faces = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++)
            for (int sign : new int[] {-1, 1}) {
                V n = along(axis, sign * grid),
                        u = along((axis + 1) % 3, grid),
                        v = along((axis + 2) % 3, grid);
                Set<V> tiles = new TreeSet<>();
                for (V p : voxels)
                    if (!voxels.contains(p.plus(n))) tiles.add(sign > 0 ? p.plus(n) : p);
                for (V p : new ArrayList<>(tiles)) {
                    if (!tiles.contains(p)) continue;
                    int w = 1, h = 1;
                    while (tiles.contains(p.plus(u.mul(w)))) w++;
                    rows:
                    while (true) {
                        for (int i = 0; i < w; i++)
                            if (!tiles.contains(p.plus(u.mul(i)).plus(v.mul(h)))) break rows;
                        h++;
                    }
                    for (int j = 0; j < h; j++)
                        for (int i = 0; i < w; i++) tiles.remove(p.plus(u.mul(i)).plus(v.mul(j)));
                    faces.add(new Facet(axis, sign, p, p.plus(u.mul(w)).plus(v.mul(h))));
                    check(faces.size() <= 4096, "Too many selectable faces");
                }
            }
        return faces;
    }
}
