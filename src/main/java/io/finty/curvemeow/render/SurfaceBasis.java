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
    private final Node tree;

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
        tree = new Node(new ArrayList<>(triangles));
    }

    // Bound both section clipping and vertex lookups on densely tessellated control nets.
    private static final class Node {
        private final V lo, hi;
        private final List<Sample> leaves;
        private final Node left, right;

        Node(List<Sample> samples) {
            var min = samples.get(0).t.a();
            var max = min;
            for (var s : samples)
                for (var p : s.t.points()) {
                    min = min.min(p);
                    max = max.max(p);
                }
            var epsilon = V.ONE.mul(4.0 / V.S);
            lo = min.minus(epsilon);
            hi = max.plus(epsilon);
            if (samples.size() <= 8) {
                leaves = List.copyOf(samples);
                left = right = null;
            } else {
                var size = hi.minus(lo);
                int axis =
                        size.x() >= size.y() && size.x() >= size.z()
                                ? 0
                                : size.y() >= size.z() ? 1 : 2;
                samples.sort(Comparator.comparingDouble(s -> s.t.center().get(axis)));
                int mid = samples.size() / 2;
                leaves = null;
                left = new Node(samples.subList(0, mid));
                right = new Node(samples.subList(mid, samples.size()));
            }
        }

        private boolean intersects(V a, V b) {
            return lo.x() <= b.x()
                    && lo.y() <= b.y()
                    && lo.z() <= b.z()
                    && hi.x() >= a.x()
                    && hi.y() >= a.y()
                    && hi.z() >= a.z();
        }

        void collect(V a, V b, List<Sample> out) {
            if (!intersects(a, b)) return;
            if (leaves != null) out.addAll(leaves);
            else {
                left.collect(a, b, out);
                right.collect(a, b, out);
            }
        }

        V normal(V p, V n) {
            if (!intersects(p, p)) return null;
            if (leaves != null) {
                for (var sample : leaves) {
                    var result = sample.normal(p, n);
                    if (result != null) return result;
                }
                return null;
            }
            var result = left.normal(p, n);
            return result != null ? result : right.normal(p, n);
        }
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
    record Window(V offset, Node local) {
        V normal(V sectionPoint, V localNormal) {
            return local == null ? null : local.normal(sectionPoint.plus(offset), localNormal);
        }
    }

    Window clip(V offset) {
        var candidates = new ArrayList<Sample>();
        tree.collect(offset, offset.plus(V.ONE.mul(16)), candidates);
        var hits = new ArrayList<Sample>();
        for (var s : candidates) {
            var poly = s.t.points();
            for (int axis = 0; axis < 3 && !poly.isEmpty(); axis++) {
                poly = cut(poly, axis, offset.get(axis), true);
                poly = cut(poly, axis, offset.get(axis) + 16, false);
            }
            if (!poly.isEmpty()) hits.add(s);
        }
        return new Window(
                offset,
                hits.isEmpty() ? null : hits.size() == triangles.size() ? tree : new Node(hits));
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
