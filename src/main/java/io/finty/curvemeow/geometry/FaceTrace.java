package io.finty.curvemeow.geometry;

import java.util.*;

/** Transient lineage within a solver or partition pass. Never infer origin from nearby geometry. */
public final class FaceTrace {
    private final Map<Tri, Face> origins = new IdentityHashMap<>();

    public FaceTrace(Body base) {
        origins.putAll(base.sources());
    }

    void tag(List<Tri> triangles, Face source) {
        for (var triangle : triangles) origins.put(triangle, source);
    }

    public Tri inherit(Tri parent, Tri child) {
        var source = origins.get(parent);
        if (source != null) origins.put(child, source);
        return child;
    }

    public Face source(Tri triangle) {
        return origins.get(triangle);
    }

    Map<Tri, Face> retained(List<Tri> triangles) {
        if (origins.isEmpty()) return Map.of();
        var kept = new HashMap<Tri, Face>();
        for (var t : triangles) {
            var source = origins.get(t);
            if (source != null) kept.put(t, source);
        }
        return kept;
    }
}
