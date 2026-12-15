package io.fin1k0.curvemeow.modeling;

import static io.fin1k0.curvemeow.modeling.Grid.*;

import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Accumulate convex prisms. Opposite, identical polygons cancel before triangulation. */
final class Solid {
    private final Map<Set<V>, List<V>> skin = new LinkedHashMap<>();
    private final V block;

    Solid(V block) {
        this.block = block;
    }

    private void emit(List<V> polygon) {
        var key = Set.copyOf(polygon);
        if (skin.remove(key) == null) skin.put(key, polygon);
    }

    static List<V> clipped(List<V> loop, int a, int b, double h0, double h1, boolean above) {
        double x = loop.get(0).get(a);
        List<V> result = new ArrayList<>();
        V prev = loop.get(loop.size() - 1);
        double last = prev.get(b) - h0;
        for (V p : loop) {
            double next = p.get(b) - (p.get(a) == x ? h0 : h1);
            if (last * next < 0) {
                V hit = prev.plus(p.minus(prev).mul(last / (last - next))).snap();
                result.add(hit);
            }
            if (above ? next >= 0 : next <= 0) result.add(p);
            prev = p;
            last = next;
        }
        return result.stream().distinct().toList();
    }

    void prism(List<V> polygon, int a, int b, V rise) {
        if (polygon.size() < 3) return;
        List<V> bottom = new ArrayList<>(polygon);
        if ((a + 1) % 3 == b) Collections.reverse(bottom);
        emit(bottom);
        var top = new ArrayList<>(bottom.stream().map(p -> p.plus(rise)).toList());
        for (int i = 0; i < bottom.size(); i++) {
            int j = (i + 1) % bottom.size();
            emit(List.of(bottom.get(j), bottom.get(i), top.get(i), top.get(j)));
        }
        Collections.reverse(top);
        emit(top);
    }

    List<Tri> triangles() {
        List<Tri> triangles = new ArrayList<>();
        for (List<V> loop : skin.values()) {
            V first = loop.get(0).minus(block);
            for (int i = 2; i < loop.size(); i++)
                triangles.add(
                        new Tri(first, loop.get(i - 1).minus(block), loop.get(i).minus(block)));
        }
        return triangles;
    }

    Mesh build() {
        if (skin.isEmpty()) return null;
        var mesh = new Mesh(triangles(), true, 0);
        return mesh.triangles().stream()
                        .allMatch(
                                t -> {
                                    var p = t.a();
                                    for (int i = 0; i < 3; i++)
                                        if ((p.get(i) == 0 || p.get(i) == 1)
                                                && t.b().get(i) == p.get(i)
                                                && t.c().get(i) == p.get(i)) return true;
                                    return false;
                                })
                ? Mesh.CUBE
                : mesh;
    }
}
