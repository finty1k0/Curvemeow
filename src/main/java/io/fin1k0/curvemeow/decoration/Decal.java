package io.fin1k0.curvemeow.decoration;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * A placement on one connected surface. The anchor survives MPD triangle reordering. Template
 * coordinates are relative to the lower corner of the projected outline.
 */
public record Decal(Tri anchor, boolean back, int axis, V origin, Style style) {
    public static final int LIMIT = 32, POINTS = 32;

    public record Style(String material, List<V> outline) {
        public Style {
            if (material.length() > 256
                    || !material.matches("#[0-9a-fA-F]{6}|[a-z0-9_.-]+:[a-z0-9/._-]+"))
                throw new Problem("decal.material");
            if (material.startsWith("#")) material = material.toUpperCase(Locale.ROOT);
            outline = List.copyOf(outline);
            if (!outline.isEmpty()) {
                if (outline.size() < 3 || outline.size() > POINTS)
                    throw new Problem("decal.polygon");
                for (V p : outline) checkPoint(p);
                validate(outline);
            }
        }
    }

    public Decal {
        if (axis < 0 || axis > 2) throw new Problem("decal.face");
        checkPoint(origin);
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(style);
    }

    private static void checkPoint(V p) {
        if (p.z() != 0 || p.sq() > 41 * 41 || !p.snap().equals(p))
            throw new Problem("decal.polygon");
    }

    public static int dominant(V n) {
        int axis = Math.abs(n.x()) >= Math.abs(n.y()) ? 0 : 1;
        return Math.abs(n.get(axis)) >= Math.abs(n.z()) ? axis : 2;
    }

    public static V project(V p, int axis) {
        return new V(p.get((axis + 1) % 3), p.get((axis + 2) % 3), 0);
    }

    public static Decal of(Tri anchor, boolean back, int axis, String material, List<V> points) {
        var flat = points.stream().map(p -> project(p, axis).snap()).toList();
        V origin = flat.stream().reduce(V::min).orElse(V.ZERO);
        var relative = new ArrayList<>(flat.stream().map(p -> p.minus(origin)).toList());
        if (!relative.isEmpty()) {
            Collections.rotate(relative, -relative.indexOf(Collections.min(relative)));
            if (relative.size() > 2
                    && relative.get(1).compareTo(relative.get(relative.size() - 1)) > 0)
                Collections.reverse(relative.subList(1, relative.size()));
        }
        return new Decal(anchor, back, axis, origin, new Style(material, relative));
    }

    public Decal transform(UnaryOperator<V> map, Tri next) {
        V direction = map.apply(V.AXES.get(axis)).minus(map.apply(V.ZERO));
        var points =
                style.outline.stream()
                        .map(
                                p -> {
                                    V q = p.plus(origin);
                                    return map.apply(
                                            V.AXES
                                                    .get((axis + 1) % 3)
                                                    .mul(q.x())
                                                    .plus(V.AXES.get((axis + 2) % 3).mul(q.y())));
                                })
                        .toList();
        return of(next, back, dominant(direction), style.material, points);
    }

    static double side(V a, V b, V p) {
        return (b.x() - a.x()) * (p.y() - a.y()) - (b.y() - a.y()) * (p.x() - a.x());
    }

    private static boolean between(V a, V b, V p) {
        return p.minus(a).dot(p.minus(b)) <= 0;
    }

    // Simple (including concave) polygons. Reject crossings, retraced edges and pinches.
    private static void validate(List<V> ps) {
        int n = ps.size();
        if (new HashSet<>(ps).size() != n) throw new Problem("decal.polygon");
        for (int i = 0; i < n; i++) {
            V a = ps.get(i), b = ps.get((i + 1) % n);
            for (int j = 0; j < n; j++) {
                V c = ps.get(j), d = ps.get((j + 1) % n);
                double ac = side(a, b, c);
                if ((ac == 0 && !c.equals(a) && !c.equals(b) && between(a, b, c))
                        || ac * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0)
                    throw new Problem("decal.polygon");
            }
        }
    }

    V local(V p) {
        return project(p, axis).minus(origin);
    }

    public boolean covers(V p) {
        var ps = style.outline;
        if (ps.isEmpty()) return true;
        V q = local(p);
        boolean in = false;
        for (int i = 0; i < ps.size(); i++) {
            V a = ps.get(i), b = ps.get((i + 1) % ps.size());
            double s = side(a, b, q);
            if (Math.abs(s) < 1e-14 && between(a, b, q)) return true;
            if ((a.y() > q.y()) != (b.y() > q.y()) && (s > 0) == (b.y() > a.y())) in = !in;
        }
        return in;
    }
}
