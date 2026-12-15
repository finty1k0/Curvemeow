package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.*;

public record Mesh(List<Tri> triangles, boolean solid, int thickness) {
    public static final Mesh CUBE = box(V.ZERO, V.ONE), RAMP = ramp();

    public Mesh {
        triangles = List.copyOf(triangles);
        if (triangles.isEmpty() || triangles.size() > (solid ? 2048 : 8192))
            throw new Problem("geometry.triangles", triangles.size());
        if (thickness < 0 || thickness > V.S || solid && thickness != 0)
            throw new Problem("geometry.thickness");
        for (Tri t : triangles)
            for (V p : t.points()) {
                p.local();
                if (!p.snap().equals(p)) throw new Problem("geometry.grid");
                if (thickness > 0) {
                    V h = t.normal().mul(0.5 * thickness / V.S);
                    p.plus(h).local();
                    p.minus(h).local();
                }
            }
        if (solid) validate(triangles);
    }

    public double volume() {
        return triangles.stream().mapToDouble(Tri::signedVolume).sum();
    }

    public boolean contains(V p) {
        return solid && contains(triangles, p);
    }

    static boolean contains(List<Tri> triangles, V p) {
        double angle = 0;
        for (Tri t : triangles) {
            V a = t.a().minus(p), b = t.b().minus(p), c = t.c().minus(p);
            double x = a.len(), y = b.len(), z = c.len();
            angle +=
                    Math.atan2(
                            a.dot(b.cross(c)),
                            x * y * z + a.dot(b) * z + b.dot(c) * x + c.dot(a) * y);
        }
        return Math.abs(angle) > Math.PI;
    }

    public record Edge(V a, V b) {
        public Edge reverse() {
            return new Edge(b, a);
        }

        public Edge key() {
            return a.compareTo(b) < 0 ? this : reverse();
        }
    }

    public static List<Edge> edges(Tri t) {
        return List.of(new Edge(t.a(), t.b()), new Edge(t.b(), t.c()), new Edge(t.c(), t.a()));
    }

    private static void checkShell(List<Tri> ts) {
        Set<Edge> edges = new HashSet<>();
        for (Tri t : ts)
            for (Edge e : edges(t)) if (!edges.add(e)) throw new Problem("geometry.duplicate", e);
        for (Edge e : edges)
            if (!edges.contains(e.reverse())) throw new Problem("geometry.open", e);
        if (ts.stream().mapToDouble(Tri::signedVolume).sum() <= 0)
            throw new Problem("geometry.volume");
        Topology.links(ts);
    }

    static void validate(List<Tri> ts) {
        try {
            checkShell(ts);
        } catch (Problem failure) {
            if (!failure.key().equals("geometry.duplicate")
                    && !failure.key().equals("geometry.vertex")) throw failure;
            // Independent closed solids may meet on a point or edge after a cut.
            // Never accept a branched edge or broken vertex link within one shell.
            var shells = FaceFans.shells(ts);
            if (shells.size() < 2) throw failure;
            for (var shell : shells) checkShell(shell);
        }
        Topology.intersections(ts);
    }

    public static void quad(List<Tri> ts, V a, V b, V c, V d) {
        ts.add(new Tri(a, b, c));
        ts.add(new Tri(a, c, d));
    }

    public static Mesh box(V lo, V hi) {
        return new Mesh(boxFaces(lo, hi), true, 0);
    }

    static List<Tri> boxFaces(V lo, V hi) {
        List<Tri> ts = new ArrayList<>();
        V d = hi.minus(lo);
        for (int i = 0; i < 3; i++) {
            int j = (i + 1) % 3, k = (i + 2) % 3;
            V u = V.AXES.get(j).mul(d.get(j)), v = V.AXES.get(k).mul(d.get(k));
            quad(ts, lo, lo.plus(v), lo.plus(v).plus(u), lo.plus(u));
            quad(ts, hi, hi.minus(u), hi.minus(u).minus(v), hi.minus(v));
        }
        return ts;
    }

    private static Mesh ramp() {
        V a = V.ZERO, b = V.X, c = new V(1, 1, 0), d = V.Z, e = new V(1, 0, 1), f = V.ONE;
        List<Tri> ts = new ArrayList<>(List.of(new Tri(a, c, b), new Tri(d, e, f)));
        quad(ts, a, b, e, d);
        quad(ts, b, c, f, e);
        quad(ts, a, d, f, c);
        return new Mesh(ts, true, 0);
    }
}
