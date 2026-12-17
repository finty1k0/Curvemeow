package io.fin1k0.curvemeow.decoration;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Prefer authored curved faces. On baked geometry follow edge-connected smooth facets. */
public final class Surfaces {
    private final Map<Tri, Form.Part> authored = new HashMap<>();
    private final Map<Mesh.Edge, List<Tri>> neighbors = new HashMap<>();
    private final Map<Tri, Set<Tri>> components = new HashMap<>();

    public Surfaces(Form form) {
        for (var part : form.parts()) for (Tri t : part.triangles()) authored.put(t, part);
        for (Tri t : form.mesh().triangles())
            for (var edge : Mesh.edges(t))
                neighbors.computeIfAbsent(edge, k -> new ArrayList<>()).add(t);
    }

    public Set<Tri> face(Tri seed) {
        var known = components.get(seed);
        if (known != null) return known;
        if (!neighbors.getOrDefault(new Mesh.Edge(seed.a(), seed.b()), List.of()).contains(seed))
            throw new Problem("decal.face");
        var found = new LinkedHashSet<Tri>();
        var queue = new ArrayDeque<Tri>();
        queue.add(seed);
        while (!queue.isEmpty()) {
            Tri t = queue.remove();
            if (!found.add(t)) continue;
            var source = authored.get(t);
            for (var e : Mesh.edges(t))
                for (Tri other : neighbors.getOrDefault(e.reverse(), List.of()))
                    if (source == authored.get(other) && (source != null || smooth(t, other)))
                        queue.add(other);
        }
        var result = Collections.unmodifiableSet(found);
        for (Tri t : found) components.put(t, result);
        return result;
    }

    public static boolean smooth(Tri a, Tri b) {
        return a.normal().dot(b.normal()) > .94;
    }
}
