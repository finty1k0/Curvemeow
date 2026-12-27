package io.finty.curvemeow.modeling;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;

import java.util.*;

/** Recover the skin of the selected, already baked cells. Air is omitted. */
public final class Assembly {
    private record Plane(V lower, int axis) {}

    private record Line(V start, int axis) {}

    private final Map<Plane, List<Tri>> interfaces = new LinkedHashMap<>();
    private final Map<Line, SortedSet<V>> cuts = new HashMap<>();
    private final List<Tri> skin = new ArrayList<>();

    public static Body join(V size, Map<V, Mesh> cells) {
        if (cells.isEmpty()) throw new Problem("edit.empty_volume");
        var ordered = new TreeMap<>(cells);
        if (ordered.values().stream().allMatch(m -> m == Mesh.CUBE))
            return Modeling.initial(size, 1, ordered.navigableKeySet(), null);
        var assembly = new Assembly();

        double volume = 0;
        for (var e : ordered.entrySet()) {
            Mesh mesh = e.getValue();
            if (!mesh.solid()) throw new Problem("geometry.solid");
            if (mesh == Mesh.CUBE
                    && V.AXES.stream()
                            .allMatch(
                                    axis ->
                                            ordered.get(e.getKey().plus(axis)) == Mesh.CUBE
                                                    && ordered.get(e.getKey().minus(axis))
                                                            == Mesh.CUBE)) {
                volume += 1;
                continue;
            }

            volume += mesh.volume();
            for (var t : mesh.triangles()) assembly.collect(e.getKey(), t, ordered);
        }
        List<Tri> shell = new ArrayList<>();
        assembly.skin.forEach(t -> assembly.conform(t, shell));
        assembly.interfaces.forEach((plane, patch) -> assembly.stitch(plane, patch, shell));
        Body body = new Body(shell);
        if (Math.abs(body.volume() - volume) > 1e-7 * Math.max(1, volume))
            throw new Problem("geometry.partition");
        return body;
    }

    private void collect(V pos, Tri t, Map<V, Mesh> cells) {
        Tri world = t.map(pos::plus);
        for (V p : world.points())
            for (int i = 0; i < 3; i++) {
                V start = Grid.put(p, i, Math.floor(p.get(i)));
                if (!start.equals(p) && start.equals(start.floor()))
                    cuts.computeIfAbsent(new Line(start, i), k -> new TreeSet<>()).add(p);
            }
        for (int axis = 0; axis < 3; axis++) {
            double x = t.a().get(axis);
            if ((x == 0 || x == 1) && t.b().get(axis) == x && t.c().get(axis) == x) {
                V other = pos.plus(Grid.along(axis, x == 0 ? -1 : 1));
                if (cells.containsKey(other)) {
                    if (cells.get(pos) == Mesh.CUBE && cells.get(other) == Mesh.CUBE) return;
                    interfaces
                            .computeIfAbsent(
                                    new Plane(pos.min(other), axis), k -> new ArrayList<>())
                            .add(world);
                    return;
                }
            }
        }
        skin.add(world);
    }

    // A plain cube has no record of the extra edge vertices of a neighboring split cap.
    private void conform(Tri tri, List<Tri> out) {
        var queue = new ArrayDeque<Tri>();
        queue.add(tri);
        next:
        while (!queue.isEmpty()) {
            Tri t = queue.remove();
            for (var edge : Mesh.edges(t)) {
                V a = edge.a(), b = edge.b();
                for (int i = 0; i < 3; i++) {
                    if (a.get(i) == b.get(i) || !Grid.put(a, i, b.get(i)).equals(b)) continue;
                    V start = Grid.put(a, i, Math.floor(Math.min(a.get(i), b.get(i))));
                    if (!start.equals(start.floor())) continue;
                    var points = cuts.get(new Line(start, i));
                    if (points == null) continue;
                    for (V p : points)
                        if (p.get(i) > Math.min(a.get(i), b.get(i))
                                && p.get(i) < Math.max(a.get(i), b.get(i))) {
                            V c = t.a().equals(a) ? t.c() : t.b().equals(a) ? t.a() : t.b();
                            queue.add(new Tri(a, p, c));
                            queue.add(new Tri(p, b, c));
                            if (queue.size() + out.size() > Body.LIMIT)
                                throw new Problem("geometry.limit");
                            continue next;
                        }
                }
            }
            out.add(t);
        }
    }

    private void stitch(Plane plane, List<Tri> patch, List<Tri> out) {
        int axis = plane.axis();
        boolean low = false, high = false;
        double area = 0;
        for (Tri t : patch) {
            double n = t.cross().get(axis);
            low |= n > 0;
            high |= n < 0;
            area += n;
        }
        if (!low || !high) {
            patch.forEach(t -> conform(t, out));
            return;
        }
        // Interior edges cancel regardless of the diagonal used to triangulate each cap.
        // Refill the remaining oriented boundary only where one side is exposed.
        List<Tri> sides = new ArrayList<>();
        for (Tri t : patch) conform(area >= 0 ? t.flip() : t, sides);
        var section = new Sections(axis, (int) plane.lower().get(axis) + 1, sides);
        var opposite = new ArrayList<Tri>();
        if (area >= 0) section.close(out, opposite);
        else section.close(opposite, out);
    }
}
