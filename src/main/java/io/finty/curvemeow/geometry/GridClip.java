package io.finty.curvemeow.geometry;

import io.finty.curvemeow.diagnostic.Problem;

import java.math.*;
import java.util.*;

/** Homogeneous lattice coordinates keep intersections exact through all six clipping planes. */
final class GridClip {
    private record Point(BigInteger x, BigInteger y, BigInteger z, BigInteger w) {
        static Point of(V p) {
            return new Point(integer(p.x()), integer(p.y()), integer(p.z()), BigInteger.ONE);
        }

        static BigInteger integer(double n) {
            return BigInteger.valueOf(Math.round(V.S * n));
        }

        BigInteger distance(int axis, BigInteger plane) {
            return (axis == 0 ? x : axis == 1 ? y : z).subtract(plane.multiply(w));
        }

        Point crossing(Point other, BigInteger a, BigInteger b) {
            a = a.abs();
            b = b.abs();
            return new Point(
                    x.multiply(b).add(other.x.multiply(a)),
                    y.multiply(b).add(other.y.multiply(a)),
                    z.multiply(b).add(other.z.multiply(a)),
                    w.multiply(b).add(other.w.multiply(a)));
        }

        double rounded(BigInteger q) {
            return new BigDecimal(q)
                            .divide(new BigDecimal(w), 0, RoundingMode.HALF_EVEN)
                            .doubleValue()
                    / V.S;
        }

        V snap() {
            return new V(rounded(x), rounded(y), rounded(z));
        }
    }

    static List<V> local(Tri triangle, V delta) {
        List<Point> polygon = triangle.points().stream().map(Point::of).toList();
        for (int axis = 0; axis < 3; axis++) {
            polygon = clip(polygon, axis, Point.integer(delta.get(axis)), 1);
            polygon = clip(polygon, axis, Point.integer(delta.get(axis) + 1), -1);
        }
        return polygon.stream().map(Point::snap).map(p -> p.minus(delta)).distinct().toList();
    }

    // For grid-aligned walls, cut polygons on all divider planes before choosing any
    // diagonals. At a three-way crossing both planes then get the exact same vertex.
    static void alignWalls(List<Tri> walls, FaceTrace sources) {
        List<Set<BigInteger>> planes = List.of(new TreeSet<>(), new TreeSet<>(), new TreeSet<>());
        for (Tri t : walls) {
            int i = 0;
            while (i < 3 && (t.a().get(i) != t.b().get(i) || t.a().get(i) != t.c().get(i))) i++;
            if (i == 3) return;
            planes.get(i).add(Point.integer(t.a().get(i)));
        }
        if (planes.stream().filter(set -> !set.isEmpty()).count() < 2) return;
        var result = new ArrayList<Tri>();
        for (Tri t : walls) {
            List<List<Point>> polygons = new ArrayList<>();
            polygons.add(t.points().stream().map(Point::of).toList());
            for (int i = 0; i < 3; i++) {
                var lo = Point.integer(t.a().min(t.b()).min(t.c()).get(i));
                var hi = Point.integer(t.a().max(t.b()).max(t.c()).get(i));
                for (var plane : planes.get(i)) {
                    if (lo.compareTo(plane) >= 0 || hi.compareTo(plane) <= 0) continue;
                    for (int j = polygons.size() - 1; j >= 0; j--) {
                        var polygon = polygons.get(j);
                        boolean above = false, below = false;
                        for (Point p : polygon) {
                            int sign = p.distance(i, plane).signum();
                            above |= sign > 0;
                            below |= sign < 0;
                        }
                        if (!above || !below) continue;
                        polygons.set(j, clip(polygon, i, plane, -1));
                        polygons.add(clip(polygon, i, plane, 1));
                        if (polygons.size() + result.size() > 8192)
                            throw new Problem("geometry.faces");
                    }
                }
            }
            if (result.size() >= 8192) throw new Problem("geometry.faces");
            if (polygons.size() == 1) {
                result.add(t);
                continue;
            }
            for (var polygon : polygons) {
                var pts = polygon.stream().map(Point::snap).distinct().toList();
                for (int i = 2; i < pts.size(); i++)
                    result.add(sources.inherit(t, new Tri(pts.get(0), pts.get(i - 1), pts.get(i))));
            }
            if (result.size() > 8192) throw new Problem("geometry.faces");
        }
        walls.clear();
        walls.addAll(result);
    }

    private static List<Point> clip(List<Point> polygon, int axis, BigInteger plane, int sign) {
        if (polygon.isEmpty()) return polygon;
        List<Point> out = new ArrayList<>();
        Point last = polygon.get(polygon.size() - 1);
        BigInteger a = last.distance(axis, plane);
        for (Point next : polygon) {
            BigInteger b = next.distance(axis, plane);
            if (a.signum() * b.signum() < 0) out.add(last.crossing(next, a, b));
            if (sign * b.signum() >= 0) out.add(next);
            last = next;
            a = b;
        }
        return out;
    }
}
