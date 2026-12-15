package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.Mesh.Edge;

import java.util.*;

/**
 * Split both patches at the same lattice samples. A cross-section may stop inside another face or
 * run all the way through it. Never extend a cut beyond the drawn triangles.
 */
final class PatchJunctions {
    private record Piece(int index, Tri face, V lo, V hi) {
        Piece(int i, Tri t) {
            this(i, t, t.a().min(t.b()).min(t.c()), t.a().max(t.b()).max(t.c()));
        }

        boolean overlaps(Piece other) {
            return lo.y() <= other.hi.y()
                    && hi.y() >= other.lo.y()
                    && lo.z() <= other.hi.z()
                    && hi.z() >= other.lo.z();
        }
    }

    private record Split(V point, Edge edge) {}

    static void conform(List<Tri> walls) {
        if (walls.size() < 2) return;
        int budget = 8000000;
        for (int pass = 0; pass < 128; pass++) {
            List<Piece> parts = new ArrayList<>(walls.size());
            for (int i = 0; i < walls.size(); i++) parts.add(new Piece(i, walls.get(i)));
            parts.sort(Comparator.comparingDouble(p -> p.lo.x()));
            Split[] splits = new Split[walls.size()];
            boolean changed = false;
            for (int i = 0; i < parts.size(); i++) {
                Piece a = parts.get(i);
                if (splits[a.index] != null) continue;
                for (int j = i + 1; j < parts.size(); j++) {
                    Piece b = parts.get(j);
                    if (b.lo.x() > a.hi.x()) break;
                    if (splits[b.index] != null || !a.overlaps(b)) continue;
                    if (--budget < 0) throw new Problem("geometry.limit");
                    int shared = 0;
                    for (V v : a.face.points()) if (vertex(b.face, v)) shared++;
                    if (shared == 3) throw new Problem("geometry.manifold");
                    if (shared == 2) continue;
                    if (intersect(a, b, splits) || intersect(b, a, splits)) {
                        changed = true;
                        if (splits[a.index] != null) break;
                    }
                }
            }
            if (!changed) {
                Topology.intersections(walls);
                return;
            }
            for (int i = 0; i < splits.length; i++)
                if (splits[i] != null) {
                    split(walls, i, splits[i]);
                    if (walls.size() > 8192) throw new Problem("geometry.faces");
                }
        }
        throw new Problem("geometry.iterations");
    }

    private static boolean vertex(Tri t, V p) {
        return t.a().equals(p) || t.b().equals(p) || t.c().equals(p);
    }

    private static boolean intersect(Piece a, Piece b, Split[] splits) {
        for (Edge e : Mesh.edges(a.face)) {
            if (!vertex(b.face, e.a()) && Surgery.on(b.face, e.a())) {
                splits[b.index] = at(b.face, e.a());
                return true;
            }
            V d = e.b().minus(e.a());
            double u = b.face.ray(e.a(), d);
            if (!(u > 1e-10 && u < 1 - 1e-10)) continue;
            V hit = e.a().plus(d.mul(u));
            V p = hit.snap();
            if (p.equals(e.a()) || p.equals(e.b())) continue;
            splits[a.index] = new Split(p, e);
            if (!vertex(b.face, p)) splits[b.index] = at(b.face, hit);
            return true;
        }
        return false;
    }

    private static Split at(Tri t, V hit) {
        for (Edge e : Mesh.edges(t)) if (Surgery.between(e, hit)) return new Split(hit.snap(), e);
        return new Split(hit.snap(), null);
    }

    private static void split(List<Tri> out, int index, Split split) {
        Tri t = out.get(index);
        V p = split.point;
        Edge e = split.edge;
        if (e == null) {
            out.set(index, new Tri(t.a(), t.b(), p));
            out.add(new Tri(t.b(), t.c(), p));
            out.add(new Tri(t.c(), t.a(), p));
        } else {
            V c = t.a().equals(e.a()) ? t.c() : t.b().equals(e.a()) ? t.a() : t.b();
            out.set(index, new Tri(e.a(), p, c));
            out.add(new Tri(p, e.b(), c));
        }
    }
}
