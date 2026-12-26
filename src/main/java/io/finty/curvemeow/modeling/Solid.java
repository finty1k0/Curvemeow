package io.finty.curvemeow.modeling;

import static io.finty.curvemeow.modeling.Grid.*;

import io.finty.curvemeow.geometry.*;

import java.util.*;

/** Accumulate convex prisms. Opposite, identical polygons cancel before triangulation. */
final class Solid {
    private final Map<Set<V>, List<V>> skin = new LinkedHashMap<>();
    private final V block;
    private final Face source;
    private final Set<List<V>> profiled = Collections.newSetFromMap(new IdentityHashMap<>());
    final Map<Tri, Face> sources = new IdentityHashMap<>();

    Solid(V block, Face source) {
        this.block = block;
        this.source = source;
    }

    private void emit(List<V> polygon) {
        emit(polygon, false);
    }

    private void emit(List<V> polygon, boolean profile) {
        var key = Set.copyOf(polygon);
        var prior = skin.remove(key);
        if (prior != null) profiled.remove(prior);
        else {
            skin.put(key, polygon);
            if (profile) profiled.add(polygon);
        }
    }

    void clippedPrism(
            List<V> loop,
            int a,
            int b,
            double h0,
            double h1,
            boolean above,
            V rise,
            boolean edited) {
        var border = edited && source != null ? new HashSet<V>() : null;
        double x = loop.get(0).get(a);
        List<V> result = new ArrayList<>();
        V prev = loop.get(loop.size() - 1);
        double last = prev.get(b) - h0;
        for (V p : loop) {
            double next = p.get(b) - (p.get(a) == x ? h0 : h1);
            if (last * next < 0) {
                V hit = prev.plus(p.minus(prev).mul(last / (last - next))).snap();
                result.add(hit);
                if (border != null) border.add(hit);
            }
            if (next == 0 && border != null) border.add(p);
            if (above ? next >= 0 : next <= 0) result.add(p);
            prev = p;
            last = next;
        }
        prism(result.stream().distinct().toList(), a, b, rise, border);
    }

    void prism(List<V> polygon, int a, int b, V rise, Set<V> border) {
        if (polygon.size() < 3) return;
        List<V> bottom = new ArrayList<>(polygon);
        if ((a + 1) % 3 == b) Collections.reverse(bottom);
        emit(bottom);
        var top = new ArrayList<>(bottom.stream().map(p -> p.plus(rise)).toList());
        for (int i = 0; i < bottom.size(); i++) {
            int j = (i + 1) % bottom.size();
            emit(
                    List.of(bottom.get(j), bottom.get(i), top.get(i), top.get(j)),
                    border != null
                            && border.contains(bottom.get(i))
                            && border.contains(bottom.get(j)));
        }
        Collections.reverse(top);
        emit(top);
    }

    List<Tri> triangles() {
        List<Tri> triangles = new ArrayList<>();
        for (List<V> loop : skin.values()) {
            V first = loop.get(0).minus(block);
            for (int i = 2; i < loop.size(); i++) {
                var t = new Tri(first, loop.get(i - 1).minus(block), loop.get(i).minus(block));
                triangles.add(t);
                if (profiled.contains(loop)) sources.put(t, source);
            }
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
