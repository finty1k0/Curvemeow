package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.*;

/** Validate vertex links and reject intersecting boundaries before building collision data. */
final class Topology {
    private record Bounds(Tri t, V min, V max) {
        Bounds(Tri t) {
            this(t, t.a().min(t.b()).min(t.c()), t.a().max(t.b()).max(t.c()));
        }

        boolean overlaps(Bounds other) {
            return min.y() <= other.max.y()
                    && max.y() >= other.min.y()
                    && min.z() <= other.max.z()
                    && max.z() >= other.min.z();
        }
    }

    static void links(List<Tri> triangles) {
        Map<V, Map<V, V>> rings = new HashMap<>();
        for (Tri t : triangles) {
            var vertices = t.points();
            for (int i = 0; i < 3; i++)
                rings.computeIfAbsent(vertices.get(i), v -> new HashMap<>())
                        .put(vertices.get((i + 1) % 3), vertices.get((i + 2) % 3));
        }
        for (var ring : rings.values()) {
            V start = ring.keySet().iterator().next(), current = start;
            int count = 0;
            do {
                current = ring.get(current);
                if (current == null || ++count > ring.size()) throw new Problem("geometry.link");
            } while (!current.equals(start));
            if (count != ring.size()) throw new Problem("geometry.vertex");
        }
    }

    static void intersections(List<Tri> triangles) {
        List<Bounds> bounds = new ArrayList<>(triangles.size());
        for (Tri t : triangles) bounds.add(new Bounds(t));
        bounds.sort(Comparator.comparingDouble(b -> b.min.x()));
        for (int i = 0; i < bounds.size(); i++) {
            Bounds a = bounds.get(i);
            for (int j = i + 1; j < bounds.size(); j++) {
                Bounds b = bounds.get(j);
                if (b.min.x() > a.max.x()) break;
                if (!a.overlaps(b)) continue;
                if (intersects(a.t, b.t)) throw new Problem("geometry.intersection", a.t.a());
            }
        }
    }

    private static boolean intersects(Tri a, Tri b) {
        V n = a.normal();
        var points = a.points();
        int common = 0;
        for (V p : b.points()) if (points.contains(p)) common++;
        if (common == 3) return true;
        if (n.cross(b.normal()).sq() < 1e-20 && Math.abs(n.dot(b.a().minus(a.a()))) < 1e-11) {
            // In a common plane the edge normals form separating axes. Mere contact is allowed.
            return !separated(a, b, n) && !separated(b, a, b.normal());
        }
        return common < 2 && (pierces(a, b) || pierces(b, a));
    }

    private static boolean separated(Tri a, Tri b, V normal) {
        for (var edge : Mesh.edges(a)) {
            V inward = normal.cross(edge.b().minus(edge.a())).unit();
            boolean outside = true;
            for (V point : b.points())
                if (inward.dot(point.minus(edge.a())) > 1e-11) {
                    outside = false;
                    break;
                }
            if (outside) return true;
        }
        return false;
    }

    private static boolean incident(Mesh.Edge edge, V p) {
        return edge.a().equals(p) || edge.b().equals(p);
    }

    private static boolean pierces(Tri a, Tri b) {
        for (var e : Mesh.edges(a)) {
            // An incident segment already meets the plane at its exact endpoint.
            // Nearly parallel rays can round that hit into the open interval.
            if (incident(e, b.a()) || incident(e, b.b()) || incident(e, b.c())) continue;
            double t = b.ray(e.a(), e.b().minus(e.a()));
            if (t > 1e-9 && t < 1 - 1e-9) return true;
        }
        return false;
    }
}
