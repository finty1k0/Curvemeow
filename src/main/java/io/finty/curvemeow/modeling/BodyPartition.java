package io.finty.curvemeow.modeling;

import static io.finty.curvemeow.modeling.Grid.*;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;

import java.util.*;

/**
 * Bisect closed solids at integer planes. Each plane owns the intersections and a single cap, used
 * with opposite winding by the two children.
 */
public final class BodyPartition {
    private static void check(boolean ok, String key) {
        if (!ok) throw new Problem(key);
    }

    private final Map<V, Mesh> cells = new TreeMap<>();
    private final Map<V, Face> sources = new TreeMap<>();
    private final FaceTrace trace;
    private V origin;
    private boolean wide;

    private BodyPartition(Body body) {
        trace = new FaceTrace(body);
    }

    public record Parts(Map<V, Mesh> cells, Map<V, Face> sources) {}

    public static Map<V, Mesh> split(Body body) {
        return indexed(body).cells();
    }

    public static Parts indexed(Body body) {
        return indexed(body, V.ZERO);
    }

    /**
     * The half-face graph has already selected the connected component. Cut each shared plane once
     * and drain the resulting slabs in world section order.
     */
    public static Parts indexed(Body body, V origin) {
        BodyPartition compiler = new BodyPartition(body);
        compiler.origin = origin;
        var vertices = body.triangles().stream().flatMap(t -> t.points().stream()).toList();
        V lo = min(vertices).floor(), hi = max(vertices).mul(-1).floor().mul(-1);
        compiler.wide = hi.minus(lo).len() > 20;
        compiler.divide(body.triangles(), 0, lo, hi);
        double sum = compiler.cells.values().stream().mapToDouble(Mesh::volume).sum();
        check(
                Math.abs(sum - body.volume()) <= 1e-5 * Math.max(1, body.volume()),
                "geometry.partition");
        return new Parts(
                Collections.unmodifiableMap(compiler.cells),
                Collections.unmodifiableMap(compiler.sources));
    }

    private void divide(List<Tri> skin, int pass, V lower, V upper) {
        int axis = pass;
        if (skin.isEmpty()) return;
        if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Cancelled");
        check(skin.size() <= 65536, "geometry.partition_limit");
        if (axis == 3) {
            V key = min(skin.stream().map(t -> t.a().min(t.b()).min(t.c())).toList()).floor();

            var local = skin.stream().map(t -> t.map(p -> p.minus(key))).toList();
            Mesh mesh = new Mesh(local, true, 0);
            if (local.stream().allMatch(BodyPartition::boundary)) mesh = Mesh.CUBE;
            else {
                // Ignore voxel walls and partition caps. A junction or surviving untracked
                // interior surface makes the whole block independent.
                Face owner = null;
                for (int i = 0; i < skin.size(); i++) {
                    if (boundary(local.get(i))) continue;
                    var face = trace.source(skin.get(i));
                    if (face == null || owner != null && owner != face) {
                        owner = null;
                        break;
                    }
                    owner = face;
                }
                if (owner != null) sources.put(key, owner);
            }

            check(cells.put(key, mesh) == null, "geometry.partition_limit");
            return;
        }
        // Keep identical Y and Z plane order even for children with different extents.
        int lo = (int) lower.get(axis), hi = (int) upper.get(axis);
        if (hi - lo <= 1) {
            divide(skin, pass + 1, lower, upper);
            return;
        }
        if (wide) {
            slabs(skin, pass, axis, lower, upper);
            return;
        }
        int plane = Math.floorDiv(lo + hi, 2);
        Map<Mesh.Edge, V> intersections = new HashMap<>();
        List<Tri> low = new ArrayList<>(), high = new ArrayList<>();
        for (Tri t : skin) {
            boolean below = false, above = false;
            for (V p : t.points()) {
                below |= p.get(axis) < plane;
                above |= p.get(axis) > plane;
            }
            if (!below || !above) {
                // An existing coplanar face belongs only to the material behind it.
                (below || !above && t.cross().get(axis) > 0 ? low : high).add(t);
                continue;
            }
            List<V> left = new ArrayList<>(), right = new ArrayList<>();
            for (Mesh.Edge e : Mesh.edges(t)) {
                double a = e.a().get(axis) - plane, b = e.b().get(axis) - plane;
                if (a <= 0) left.add(e.a());
                if (a >= 0) right.add(e.a());
                if (a * b < 0) {
                    V hit =
                            intersections.computeIfAbsent(
                                    e.key(),
                                    k -> {
                                        V d = k.b().minus(k.a());
                                        return k.a().plus(
                                                        d.mul(
                                                                (plane - k.a().get(axis))
                                                                        / d.get(axis)))
                                                .snap();
                                    });
                    left.add(hit);
                    right.add(hit);
                }
            }
            emit(left, low, t);
            emit(right, high, t);
        }
        new Sections(axis, plane, low).close(low, high);
        divide(low, pass, lower, put(upper, axis, plane));
        divide(high, pass, put(lower, axis, plane), upper);
    }

    // Clip original edges directly against both slab planes. Repeated bisection of
    // triangulated children otherwise creates exponentially many very thin triangles.
    private void slabs(List<Tri> skin, int pass, int axis, V lower, V upper) {
        int offset = (int) origin.get(axis);
        var layers = new TreeMap<Integer, List<Tri>>();
        for (var t : skin) {
            double a = t.a().min(t.b()).min(t.c()).get(axis),
                    b = t.a().max(t.b()).max(t.c()).get(axis);
            int begin = (int) Math.floor(a);
            if (a == b && a == begin && t.cross().get(axis) > 0) begin--;
            for (int start = begin; start < b || start == begin; start++) {
                if (Thread.currentThread().isInterrupted())
                    throw new IllegalStateException("Cancelled");
                var layer = layers.computeIfAbsent(start, k -> new ArrayList<>());
                int end = start + 1;
                if (a >= start && b <= end) {
                    layer.add(t);
                    continue;
                }
                var polygon = new ArrayList<V>();
                for (var edge : Mesh.edges(t)) {
                    double x = edge.a().get(axis), y = edge.b().get(axis);
                    if (x >= start && x <= end) polygon.add(edge.a());
                    if (x < start && y > start) polygon.add(hit(edge, axis, start));
                    if (x < end && y > end || y < end && x > end) polygon.add(hit(edge, axis, end));
                    if (x > start && y < start) polygon.add(hit(edge, axis, start));
                }
                emit(polygon, layer, t);
            }
        }
        // All integer planes (including section planes) are cut exactly once. Group
        // adjacent slabs by their world section, retaining the shared cap across a boundary.
        while (!layers.isEmpty()) {
            int boundary = ((layers.firstKey() + offset) | 15) - offset;
            while (!layers.isEmpty() && layers.firstKey() <= boundary) {
                var e = layers.pollFirstEntry();
                int start = e.getKey(), end = start + 1;
                var layer = e.getValue();
                if (layers.containsKey(end))
                    new Sections(axis, end, layer).close(layer, layers.get(end));
                divide(
                        layer,
                        pass + 1,
                        put(lower, axis, Math.max(start, lower.get(axis))),
                        put(upper, axis, Math.min(end, upper.get(axis))));
            }
        }
    }

    private static V hit(Mesh.Edge edge, int axis, int plane) {
        var k = edge.key();
        V d = k.b().minus(k.a());
        return k.a().plus(d.mul((plane - k.a().get(axis)) / d.get(axis))).snap();
    }

    private void emit(List<V> polygon, List<Tri> out, Tri parent) {
        // Canonical diagonal even when a previously generated cap is traversed backwards.
        List<V> loop = new ArrayList<>(new LinkedHashSet<>(polygon));
        if (loop.size() < 3) return;
        Collections.rotate(loop, -loop.indexOf(Collections.min(loop)));
        for (int i = 2; i < loop.size(); i++)
            out.add(trace.inherit(parent, new Tri(loop.get(0), loop.get(i - 1), loop.get(i))));
    }

    public static boolean boundary(Tri t) {
        for (int i = 0; i < 3; i++) {
            double x = t.a().get(i);
            if ((x == 0 || x == 1) && t.b().get(i) == x && t.c().get(i) == x) return true;
        }
        return false;
    }
}
