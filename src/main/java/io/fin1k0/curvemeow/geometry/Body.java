package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.*;

/** Immutable working solid. Only a local Mesh can enter a Form, template or world cell. */
public record Body(List<Tri> triangles) {
    public static final int LIMIT = 32768;

    public Body {
        triangles = List.copyOf(triangles);
        if (triangles.isEmpty() || triangles.size() > LIMIT)
            throw new Problem("geometry.triangles", triangles.size());
        for (Tri t : triangles) for (V p : t.points()) check(p);
        Mesh.validate(triangles);
    }

    private static void check(V p) {
        if (!p.equals(p.snap()) || p.sq() > 128 * 128) throw new Problem("geometry.grid");
    }

    public static Body box(V lo, V hi) {
        if (!lo.min(hi).equals(lo)) throw new Problem("geometry.volume");
        return new Body(Mesh.boxFaces(lo, hi));
    }

    public boolean contains(V p) {
        return Mesh.contains(triangles, p);
    }

    public double volume() {
        return triangles.stream().mapToDouble(Tri::signedVolume).sum();
    }

    public Body edit(boolean add, List<Face> faces, V seed) {
        check(seed);
        List<Tri> patch = Form.tessellate(faces, new ArrayList<>());
        for (Tri t : patch) for (V p : t.points()) check(p);
        for (var choice : Surgery.solve(this, patch, add))
            if (Surgery.inside(choice.region().triangles(), seed)) return choice.result();
        throw new Problem("history.seed");
    }
}
