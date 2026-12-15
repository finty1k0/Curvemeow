package io.fin1k0.curvemeow.editor;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Resolve unordered clicks only. Serialized faces already have edge-indexed control nodes. */
final class QuadOrder {
    static List<V> arrange(List<V> clicks, List<Face> neighbors) {
        var points = clicks.stream().sorted().toList();
        Set<Mesh.Edge> existing = new HashSet<>();
        for (Face f : neighbors)
            for (int i = 0; i < f.corners(); i++)
                existing.add(new Mesh.Edge(f.point(i), f.point((i + 1) % f.corners())));

        List<V> best = null;
        int shared = -1;
        double area = 0;
        // Fix the first vertex. Only three distinct boundary loops remain up to reversal.
        for (int opposite = 1; opposite <= 3; opposite++) {
            V a = points.get(0),
                    b = points.get(opposite == 1 ? 2 : 1),
                    c = points.get(opposite),
                    d = points.get(opposite == 3 ? 2 : 3);
            List<V> loop = List.of(a, b, c, d);
            V normal = c.minus(a).cross(d.minus(b));
            int forward = 0, reverse = 0;
            boolean convex = true;
            for (int i = 0; i < 4; i++) {
                V p = loop.get(i), q = loop.get((i + 1) % 4), r = loop.get((i + 2) % 4);
                // Test turns in the projection perpendicular to this loop's area vector.
                if (q.minus(p).cross(r.minus(q)).dot(normal) <= 0) {
                    convex = false;
                    break;
                }
                if (existing.contains(new Mesh.Edge(p, q))) forward++;
                if (existing.contains(new Mesh.Edge(q, p))) reverse++;
            }
            if (!convex) continue;
            // Non-planar QUAD9 corners can have several projections. Preserve seams first.
            int matches = forward + reverse;
            if (matches > shared || matches == shared && normal.sq() > area) {
                best = forward > reverse ? List.of(a, d, c, b) : loop;
                shared = matches;
                area = normal.sq();
            }
        }
        if (best == null) throw new Problem("draft.quad");
        return best;
    }
}
