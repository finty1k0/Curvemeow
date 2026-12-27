package io.finty.curvemeow.render;

import io.finty.curvemeow.geometry.*;

import java.util.*;

/**
 * One tessellation per immutable control net. Only a clipped view is retained by a section. All
 * computations stay relative to the integer source origin until the final vertex upload.
 */
final class SurfaceBasis {
    private static final Map<Face, SurfaceBasis> cache = new LinkedHashMap<>(64, .75f, true);
    private static int weight;

    static SurfaceBasis of(Face face) {
        synchronized (cache) {
            var cached = cache.get(face);
            if (cached != null) return cached;
        }
        var built = new SurfaceBasis(face);
        synchronized (cache) {
            var prior = cache.putIfAbsent(face, built);
            if (prior != null) return prior;
            weight += built.triangles.size();
            while (weight > 131072 || cache.size() > 512)
                weight -= cache.remove(cache.keySet().iterator().next()).triangles.size();
            return built;
        }
    }

    private final List<Sample> triangles;

    private SurfaceBasis(Face face) {
        var tris = face.tessellate(face.divisions());
        var normals = new HashMap<V, V>();
        for (var t : tris) {
            var weighted = t.cross();
            for (var v : t.points()) normals.merge(v, weighted, V::plus);
        }
        normals.replaceAll((v, n) -> n.sq() > 0 ? n.unit() : V.ZERO);
        triangles =
                tris.stream()
                        .map(
                                t ->
                                        new Sample(
                                                t,
                                                normals.get(t.a()),
                                                normals.get(t.b()),
                                                normals.get(t.c())))
                        .toList();
    }

    private record Sample(Tri t, V a, V b, V c) {
        V normal(V p, V direction) {
            V x = t.b().minus(t.a()), y = t.c().minus(t.a()), q = p.minus(t.a()), n = x.cross(y);
            if (Math.abs(n.dot(q)) > n.len() * 4 / V.S) return null;
            double u = q.cross(y).dot(n) / n.sq(), v = x.cross(q).dot(n) / n.sq();
            if (u < -1e-6 || v < -1e-6 || u + v > 1.000001) return null;
            var result = a.mul(1 - u - v).plus(b.mul(u)).plus(c.mul(v));
            if (result.sq() == 0) return null;
            result = result.unit();
            double dot = result.dot(direction);
            if (Math.abs(dot) < .90) return null;
            return dot < 0 ? result.mul(-1) : result;
        }
    }

    /**
     * A section may contain only a small piece of a face and may have missing members. Source
     * polygons are guides, never used to fill an unobserved hole.
     */
    record Window(V offset, List<Sample> samples) {
        V normal(V sectionPoint, V localNormal) {
            V point = sectionPoint.plus(offset);
            for (var sample : samples) {
                var result = sample.normal(point, localNormal);
                if (result != null) return result;
            }
            return null;
        }
    }

    Window clip(V offset) {
        var hits = new ArrayList<Sample>();
        for (var s : triangles) {
            var poly = s.t.points();
            for (int axis = 0; axis < 3 && !poly.isEmpty(); axis++) {
                poly = cut(poly, axis, offset.get(axis), true);
                poly = cut(poly, axis, offset.get(axis) + 16, false);
            }
            if (!poly.isEmpty()) hits.add(s);
        }
        return new Window(offset, List.copyOf(hits));
    }

    private static List<V> cut(List<V> loop, int axis, double bound, boolean lower) {
        if (loop.isEmpty()) return loop;
        var result = new ArrayList<V>(loop.size() + 1);
        V prev = loop.get(loop.size() - 1);
        for (V p : loop) {
            double a = prev.get(axis) - bound, b = p.get(axis) - bound;
            if ((a < 0 && b > 0) || (a > 0 && b < 0)) {
                // Identical evaluation order on either side of the clipping plane.
                V first = a < 0 ? prev : p, last = a < 0 ? p : prev;
                var delta = last.minus(first);
                result.add(first.plus(delta.mul((bound - first.get(axis)) / delta.get(axis))));
            }
            if (lower ? b >= 0 : b <= 0) result.add(p);
            prev = p;
        }
        return result;
    }
}
