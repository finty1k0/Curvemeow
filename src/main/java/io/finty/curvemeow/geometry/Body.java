package io.finty.curvemeow.geometry;

import io.finty.curvemeow.diagnostic.Problem;

import java.util.*;

/** Immutable working solid. Only a local Mesh can enter a Form, template or world cell. */
public record Body(List<Tri> triangles, Map<Tri, Face> sources) {
    public static final int LIMIT = 32768;

    public Body(List<Tri> triangles) {
        this(triangles, Map.of());
    }

    public Body {
        triangles = List.copyOf(triangles);
        sources = Map.copyOf(sources);
        if (triangles.isEmpty() || triangles.size() > LIMIT)
            throw new Problem("geometry.triangles", triangles.size());
        for (Tri t : triangles) for (V p : t.points()) check(p);
        Mesh.validate(triangles);
    }

    private static void check(V p) {
        if (!p.equals(p.snap()) || p.len() > 86000200) throw new Problem("geometry.grid");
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

    /** The preview and the authoritative edit use the same region solver. */
    public record Choice(Body result, Body region, V seed) {}

    public List<Choice> choices(boolean add, List<Face> faces) {
        var trace = new FaceTrace(this);
        List<Tri> patch = Form.tessellate(faces, new ArrayList<>(), trace);
        for (Tri t : patch) for (V p : t.points()) check(p);
        return Surgery.solve(this, patch, add, trace).stream()
                .map(r -> new Choice(r.result(), r.region(), r.seed()))
                .toList();
    }

    public Body edit(boolean add, List<Face> faces, V seed) {
        check(seed);
        for (var choice : choices(add, faces))
            if (Surgery.inside(choice.region().triangles(), seed)) return choice.result();
        throw new Problem("history.seed");
    }
}
