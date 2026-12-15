package io.fin1k0.curvemeow.modeling;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.geometry.Mesh.Edge;

import java.util.*;

/**
 * Fill directed openings in one grid plane. Advancing the boundary also handles multiple components
 * and islands inside holes, without a fan across a concavity.
 */
final class Sections {
    private static void check(boolean ok, String key) {
        if (!ok) throw new Problem(key);
    }

    private final int axis, u, v;
    private final Set<Edge> front = new LinkedHashSet<>();
    private final Set<V> vertices = new LinkedHashSet<>();

    Sections(int axis, int plane, List<Tri> skin) {
        this.axis = axis;
        u = (axis + 1) % 3;
        v = (axis + 2) % 3;
        for (Tri t : skin)
            for (Edge edge : Mesh.edges(t))
                if (edge.a().get(axis) == plane && edge.b().get(axis) == plane)
                    toggle(edge.reverse());
        for (Edge e : front) {
            vertices.add(e.a());
            vertices.add(e.b());
        }
        check(vertices.size() <= 4096, "geometry.partition_limit");
    }

    private void toggle(Edge e) {
        if (!front.remove(e.reverse())) check(front.add(e), "geometry.partition");
    }

    // All operands are binary grid coordinates and span at most 32 blocks.
    private double side(V a, V b, V c) {
        return (b.get(u) - a.get(u)) * (c.get(v) - a.get(v))
                - (b.get(v) - a.get(v)) * (c.get(u) - a.get(u));
    }

    private boolean crosses(V a, V b, Edge e) {
        return side(a, b, e.a()) * side(a, b, e.b()) < 0
                && side(e.a(), e.b(), a) * side(e.a(), e.b(), b) < 0;
    }

    private boolean clear(V a, V b, V c) {
        for (V p : vertices) {
            if (p.equals(a) || p.equals(b) || p.equals(c)) continue;
            if (side(a, b, p) >= 0 && side(b, c, p) >= 0 && side(c, a, p) >= 0) return false;
        }
        for (Edge e : front) if (crosses(b, c, e) || crosses(c, a, e)) return false;
        return true;
    }

    private V choose(V a, V b) {
        // Prefer a nearby tip to keep later perpendicular cuts short.
        List<V> candidates = new ArrayList<>();
        for (V c : vertices) if (side(a, b, c) > 0) candidates.add(c);
        candidates.sort(Comparator.comparingDouble(c -> c.minus(a).sq() + c.minus(b).sq()));
        for (V c : candidates) if (clear(a, b, c)) return c;
        throw new Problem("geometry.partition");
    }

    void close(List<Tri> low, List<Tri> high) {
        int remaining = front.size() * 3;
        while (!front.isEmpty()) {
            check(remaining-- > 0, "geometry.partition");
            Edge e = front.iterator().next();
            V a = e.a(), b = e.b(), c = choose(a, b);
            Tri t = new Tri(a, b, c);
            low.add(t);
            high.add(t.flip());
            for (Edge side : Mesh.edges(t)) toggle(side.reverse());
            // Retired boundary points cannot be reused as new triangle tips.
            for (V p : t.points())
                if (front.stream().noneMatch(x -> x.a().equals(p))) vertices.remove(p);
        }
    }
}
