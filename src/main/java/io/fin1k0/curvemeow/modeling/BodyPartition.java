package io.fin1k0.curvemeow.modeling;

import static io.fin1k0.curvemeow.modeling.Grid.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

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
    private int count;

    private BodyPartition() {}

    public static Map<V, Mesh> split(Body body) {
        BodyPartition compiler = new BodyPartition();
        var vertices = body.triangles().stream().flatMap(t -> t.points().stream()).toList();
        V lo = min(vertices).floor(), hi = max(vertices).mul(-1).floor().mul(-1);
        compiler.divide(body.triangles(), 0, lo, hi);
        double sum = compiler.cells.values().stream().mapToDouble(Mesh::volume).sum();
        check(
                Math.abs(sum - body.volume()) <= 1e-5 * Math.max(1, body.volume()),
                "geometry.partition");
        return Collections.unmodifiableMap(compiler.cells);
    }

    private void divide(List<Tri> skin, int axis, V lower, V upper) {
        if (skin.isEmpty()) return;
        if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Cancelled");
        check(skin.size() <= 65536, "geometry.partition_limit");
        if (axis == 3) {
            V key = min(skin.stream().map(t -> t.a().min(t.b()).min(t.c())).toList()).floor();
            check(cells.size() < 128, "geometry.partition_limit");
            var local = skin.stream().map(t -> t.map(p -> p.minus(key))).toList();
            Mesh mesh = new Mesh(local, true, 0);
            if (local.stream().allMatch(BodyPartition::boundary)) mesh = Mesh.CUBE;
            count += mesh.triangles().size();
            check(count <= 32768 && cells.put(key, mesh) == null, "geometry.partition_limit");
            return;
        }
        // Keep identical Y and Z plane order even for children with different extents.
        int lo = (int) lower.get(axis), hi = (int) upper.get(axis);
        if (hi - lo <= 1) {
            divide(skin, axis + 1, lower, upper);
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
            emit(left, low);
            emit(right, high);
        }
        new Sections(axis, plane, low).close(low, high);
        divide(low, axis, lower, put(upper, axis, plane));
        divide(high, axis, put(lower, axis, plane), upper);
    }

    private static void emit(List<V> polygon, List<Tri> out) {
        // Canonical diagonal even when a previously generated cap is traversed backwards.
        List<V> loop = new ArrayList<>(new LinkedHashSet<>(polygon));
        if (loop.size() < 3) return;
        Collections.rotate(loop, -loop.indexOf(Collections.min(loop)));
        for (int i = 2; i < loop.size(); i++)
            out.add(new Tri(loop.get(0), loop.get(i - 1), loop.get(i)));
    }

    private static boolean boundary(Tri t) {
        for (int i = 0; i < 3; i++) {
            double x = t.a().get(i);
            if ((x == 0 || x == 1) && t.b().get(i) == x && t.c().get(i) == x) return true;
        }
        return false;
    }
}
