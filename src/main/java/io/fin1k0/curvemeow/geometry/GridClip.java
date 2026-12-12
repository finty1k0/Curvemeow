package io.fin1k0.curvemeow.geometry;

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
