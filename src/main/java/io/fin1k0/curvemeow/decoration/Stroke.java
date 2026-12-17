package io.fin1k0.curvemeow.decoration;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/**
 * A pick and an optional outline in selection coordinates. An empty material erases the top layer
 * at the pick. Connected cells share a projection, including on ramps.
 */
public record Stroke(V cell, Tri anchor, boolean back, V hit, String material, List<V> points) {
    public Stroke {
        points = List.copyOf(points);
        if (points.size() > Decal.POINTS || material.length() > 256 || !cell.floor().equals(cell))
            throw new Problem("decal.data");
        if (material.isEmpty() && !points.isEmpty()) throw new Problem("decal.data");
        hit.local();
    }

    public record Placement(V cell, Decal decal, List<Tri> preview) {}

    private record Patch(V cell, Tri seed) {}

    public List<Placement> place(Map<V, Form> forms) {
        if (!forms.containsKey(cell) || back && forms.get(cell).mesh().solid())
            throw new Problem("decal.face");
        int axis = Decal.dominant(anchor.normal());
        var result = new ArrayList<Placement>();
        var surfaces = new HashMap<V, Surfaces>();
        var boundaries = new HashMap<Mesh.Edge, List<Patch>>();
        int total = 0;
        for (var entry : forms.entrySet()) {
            V offset = entry.getKey();
            var mesh = entry.getValue().mesh();
            if ((total += mesh.triangles().size()) > 65536) throw new Problem("decal.limit");
            if (forms.size() == 1 || back && mesh.solid()) continue;
            for (Tri t : mesh.triangles())
                for (var edge : Mesh.edges(t)) {
                    if (boundary(edge))
                        boundaries
                                .computeIfAbsent(move(edge, offset), k -> new ArrayList<>())
                                .add(new Patch(offset, t));
                }
        }
        var todo = new ArrayDeque<Patch>();
        todo.add(new Patch(cell, anchor));
        Set<Set<Tri>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!todo.isEmpty()) {
            Patch patch = todo.remove();
            V offset = patch.cell;
            Form form = forms.get(offset);
            var face = surfaces.computeIfAbsent(offset, k -> new Surfaces(form)).face(patch.seed);
            if (!seen.add(face)) continue;
            var seed =
                    face.stream()
                            .min(
                                    Comparator.comparing(Tri::a)
                                            .thenComparing(Tri::b)
                                            .thenComparing(Tri::c))
                            .orElseThrow();
            var decal =
                    Decal.of(
                            seed,
                            back,
                            axis,
                            material,
                            points.stream().map(p -> p.minus(offset)).toList());
            List<Tri> preview = SurfacePartition.coverage(face, decal);
            if (!preview.isEmpty()) result.add(new Placement(offset, decal, preview));
            if (!boundaries.isEmpty())
                for (Tri t : face)
                    for (var edge : Mesh.edges(t)) {
                        if (!boundary(edge)) continue;
                        for (var other :
                                boundaries.getOrDefault(move(edge.reverse(), offset), List.of()))
                            if (!offset.equals(other.cell)
                                    && offset.minus(other.cell).sq() == 1
                                    && Surfaces.smooth(t, other.seed)) todo.add(other);
                    }
        }
        if (result.isEmpty()) throw new Problem("decal.face");
        return List.copyOf(result);
    }

    private static boolean boundary(Mesh.Edge e) {
        for (int i = 0; i < 3; i++)
            if (e.a().get(i) == e.b().get(i) && (e.a().get(i) == 0 || e.a().get(i) == 1))
                return true;
        return false;
    }

    private static Mesh.Edge move(Mesh.Edge e, V offset) {
        return new Mesh.Edge(e.a().plus(offset), e.b().plus(offset));
    }

    public Decal pick(Form form, List<Decal> layers) {
        var face = new Surfaces(form).face(anchor);
        for (int i = layers.size() - 1; i >= 0; i--) {
            var d = layers.get(i);
            if (d.back() == back && face.contains(d.anchor()) && d.covers(hit)) return d;
        }
        throw new Problem("decal.empty");
    }
}
