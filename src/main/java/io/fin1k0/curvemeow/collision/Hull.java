package io.fin1k0.curvemeow.collision;

import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Immutable SAT projections. Complex meshes use a median-split BVH over triangle prisms. */
public final class Hull {
    public static final double EPS = 1e-8;

    public record Hit(double time, V normal) {}

    public record Box(V lo, V hi) {
        public Box move(V d) {
            return new Box(lo.plus(d), hi.plus(d));
        }

        public V center() {
            return lo.plus(hi).mul(.5);
        }

        public V half() {
            return hi.minus(lo).mul(.5);
        }

        public Box union(Box b) {
            return new Box(lo.min(b.lo), hi.max(b.hi));
        }

        public boolean contains(Box other) {
            for (int i = 0; i < 3; i++)
                if (other.lo.get(i) < lo.get(i) || other.hi.get(i) > hi.get(i)) return false;
            return true;
        }

        public boolean touches(Box b) {
            for (int i = 0; i < 3; i++)
                if (lo.get(i) > b.hi.get(i) + EPS || hi.get(i) < b.lo.get(i) - EPS) return false;
            return true;
        }
    }

    private record Axis(V n, double low, double high) {}

    private final Box bounds;
    private final List<Axis> axes;
    private final Hull left, right;
    private final Mesh mesh;
    private final boolean box;

    public Hull(Mesh mesh) {
        this(mesh, mesh.triangles(), mesh.thickness() * .5 / V.S);
    }

    private Hull(Mesh source, List<Tri> ts, double h) {
        mesh = source;
        V lo = V.ONE, hi = V.ZERO;
        Set<V> points = new LinkedHashSet<>();
        for (Tri t : ts)
            for (V p : t.points()) {
                V delta = h == 0 ? V.ZERO : t.normal().mul(h);
                points.add(p.minus(delta));
                points.add(p.plus(delta));
            }
        for (V p : points) {
            lo = lo.min(p);
            hi = hi.max(p);
        }
        bounds = new Box(lo, hi);
        boolean convex = source != null && source.solid() && ts.size() <= 128;
        if (convex)
            outer:
            for (Tri t : ts) {
                V n = t.normal();
                for (V p : points)
                    if (n.dot(p.minus(t.a())) > 1e-11) {
                        convex = false;
                        break outer;
                    }
            }
        V size = hi.minus(lo);
        box =
                convex
                        && ts.stream()
                                .allMatch(
                                        t ->
                                                V.AXES.stream()
                                                        .anyMatch(
                                                                a ->
                                                                        Math.abs(t.normal().dot(a))
                                                                                == 1));
        if (ts.size() > 1 && !convex) {
            int i = size.x() > size.y() ? 0 : 1;
            final int split = size.get(i) > size.z() ? i : 2;
            List<Tri> sorted = new ArrayList<>(ts);
            sorted.sort(Comparator.comparingDouble(t -> t.center().get(split)));
            int mid = sorted.size() / 2;
            left = new Hull(null, sorted.subList(0, mid), h);
            right = new Hull(null, sorted.subList(mid, sorted.size()), h);
            axes = null;
        } else {
            left = right = null;
            // At the edge of a triangle the face and several edge axes may reach
            // contact together. Prefer a supporting face over a tessellation diagonal.
            Set<V> normals = new LinkedHashSet<>();
            for (Tri t : ts) normals.add(t.normal());
            normals.addAll(V.AXES);
            for (Tri t : ts) {
                V n = t.normal();
                for (Mesh.Edge edge : Mesh.edges(t)) {
                    V d = edge.b().minus(edge.a());
                    for (V a : V.AXES) normals.add(a.cross(d));
                    if (h > 0) normals.add(n.cross(d));
                }
                if (h > 0) for (V a : V.AXES) normals.add(a.cross(n));
            }
            axes = new ArrayList<>();
            for (V axis : normals)
                if (axis.sq() > 0) {
                    V n = axis.unit();
                    double min = Double.POSITIVE_INFINITY, max = -min;
                    for (V p : points) {
                        double d = n.dot(p);
                        min = Math.min(min, d);
                        max = Math.max(max, d);
                    }
                    axes.add(new Axis(n, min, max));
                }
        }
    }

    public Box box() {
        return box ? bounds : null;
    }

    public boolean overlaps(Box b) {
        if (!bounds.touches(b)) return false;
        if (left != null)
            return left.overlaps(b)
                    || right.overlaps(b)
                    || mesh != null && mesh.contains(b.center());
        return solve(b, V.ZERO, true) != null;
    }

    public Hit sweep(Box b, V d) {
        if (!bounds.touches(b.union(b.move(d)))) return null;
        if (left == null) return solve(b, d, false);
        return earlier(left.sweep(b, d), right.sweep(b, d));
    }

    public static Hit earlier(Hit a, Hit b) {
        if (a == null) return b;
        if (b == null) return a;
        if (Math.abs(a.time - b.time) < EPS) return b.normal.y() > a.normal.y() ? b : a;
        return a.time < b.time ? a : b;
    }

    public static Hit againstBox(Box b, V d, Box fixed) {
        return interval(b, d, false, null, fixed);
    }

    private Hit solve(Box b, V d, boolean staticTest) {
        return interval(b, d, staticTest, axes, null);
    }

    private static Hit interval(Box b, V d, boolean staticTest, List<Axis> axes, Box fixed) {
        V c = b.center(), h = b.half(), normal = null;
        double enter = -Double.MAX_VALUE, exit = Double.MAX_VALUE;
        // When the sweep starts inside, entry time is in the past. Track the nearest
        // exit plane in block units, independent of the requested velocity.
        double depth = Double.POSITIVE_INFINITY, separatingSpeed = 0;
        V outward = null;
        for (int i = 0; i < (axes == null ? 3 : axes.size()); i++) {
            V n = axes == null ? V.AXES.get(i) : axes.get(i).n;
            double r = Math.abs(h.x() * n.x()) + Math.abs(h.y() * n.y()) + Math.abs(h.z() * n.z());
            double low = (axes == null ? fixed.lo.get(i) : axes.get(i).low) - r - c.dot(n);
            double high = (axes == null ? fixed.hi.get(i) : axes.get(i).high) + r - c.dot(n);
            double speed = n.dot(d);
            if (!staticTest && enter < 0) {
                boolean lower = -low < high;
                double distance = lower ? -low : high;
                double rate = lower ? -speed : speed;
                if (distance < depth - EPS
                        || Math.abs(distance - depth) <= EPS && rate > separatingSpeed) {
                    depth = distance;
                    separatingSpeed = rate;
                    outward = lower ? n.mul(-1) : n;
                }
            }
            if (Math.abs(speed) < 1e-12) {
                if (low >= -EPS || high <= EPS) return null;
                continue;
            }
            double t = (speed > 0 ? low : high) / speed;
            if (t > enter + 1e-10) {
                normal = speed > 0 ? n.mul(-1) : n;
            }
            enter = Math.max(enter, t);
            exit = Math.min(exit, (speed > 0 ? high : low) / speed);
            if (enter > exit || exit < 0 || enter > 1) return null;
        }
        if (staticTest) return new Hit(0, V.ZERO);
        if (normal == null || exit <= Math.max(0, enter) + 1e-12) return null;
        if (enter < 0) return separatingSpeed < -1e-12 ? new Hit(0, outward) : null;
        return new Hit(enter, normal);
    }
}
