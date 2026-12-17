package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.List;
import java.util.function.UnaryOperator;

public record Tri(V a, V b, V c) {
    public Tri {
        if (b.minus(a).cross(c.minus(a)).sq() == 0) throw new Problem("geometry.degenerate");
    }

    public V cross() {
        return b.minus(a).cross(c.minus(a));
    }

    public V normal() {
        return cross().unit();
    }

    public V center() {
        return a.plus(b).plus(c).mul(1.0 / 3);
    }

    public List<V> points() {
        return List.of(a, b, c);
    }

    public Tri flip() {
        return new Tri(a, c, b);
    }

    public Tri map(UnaryOperator<V> f) {
        return new Tri(f.apply(a), f.apply(b), f.apply(c));
    }

    /** Positive-area overlap on the same oriented plane. Edge contact alone is insufficient. */
    public boolean overlapsSurface(Tri other) {
        V n = normal(), m = other.normal();
        return n.dot(m) > 0
                && n.cross(m).sq() < 1e-20
                && Math.abs(n.dot(other.a.minus(a))) < 1e-11
                && !separatedFrom(other, n)
                && !other.separatedFrom(this, m);
    }

    boolean separatedFrom(Tri other, V normal) {
        var vertices = points();
        for (int i = 0; i < 3; i++) {
            V start = vertices.get(i);
            V inward = normal.cross(vertices.get((i + 1) % 3).minus(start)).unit();
            boolean outside = true;
            for (V point : other.points())
                if (inward.dot(point.minus(start)) > 1e-11) {
                    outside = false;
                    break;
                }
            if (outside) return true;
        }
        return false;
    }

    public double signedVolume() {
        return a.dot(b.cross(c)) / 6;
    }

    public double ray(V p, V d) {
        V e = b.minus(a), f = c.minus(a), h = d.cross(f);
        double det = e.dot(h);
        if (Math.abs(det) < 1e-18) return Double.POSITIVE_INFINITY;
        V s = p.minus(a), q = s.cross(e);
        double u = s.dot(h) / det, v = d.dot(q) / det, t = f.dot(q) / det;
        return u >= -1e-9 && v >= -1e-9 && u + v <= 1 + 1e-9 && t >= 0 && t <= 1
                ? t
                : Double.POSITIVE_INFINITY;
    }
}
