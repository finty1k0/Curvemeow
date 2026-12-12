package io.fin1k0.curvemeow.geometry;

import java.util.*;
import java.util.function.UnaryOperator;

/** TRI3 / QUAD4 / TRI6 / QUAD9 in MPD order. Null midpoints mean LINE, null center means AUTO. */
public record Face(List<V> nodes, int minDiv) {
    public Face {
        nodes = Collections.unmodifiableList(new ArrayList<>(nodes));
        int count = nodes.size();
        if (count != 3 && count != 4 && count != 6 && count != 9)
            throw new IllegalArgumentException("Invalid node count");
        if (count <= 4 ? minDiv != 1 : !List.of(2, 4, 8, 16).contains(minDiv))
            throw new IllegalArgumentException("Invalid minDiv");
        int n = count == 6 ? 3 : Math.min(count, 4);
        if (new HashSet<>(nodes.subList(0, n)).size() != n || nodes.subList(0, n).contains(null))
            throw new IllegalArgumentException("Missing or repeated corner");
        if (count == 4) {
            V normal = new Tri(nodes.get(0), nodes.get(1), nodes.get(2)).normal();
            if (Math.abs(normal.dot(nodes.get(3).minus(nodes.get(0)))) > 1e-10)
                throw new IllegalArgumentException("QUAD4 不共面");
            for (int i = 1; i < 4; i++)
                if (new Tri(nodes.get(i), nodes.get((i + 1) % 4), nodes.get((i + 2) % 4))
                                .cross()
                                .dot(normal)
                        <= 0) throw new IllegalArgumentException("QUAD4 非凸或绕序错误");
        }
    }

    public static Face of(List<V> corners, boolean curved) {
        List<V> nodes = new ArrayList<>(corners);
        if (curved) nodes.addAll(Collections.nCopies(corners.size() == 3 ? 3 : 5, null));
        return new Face(nodes, curved ? 2 : 1);
    }

    public int corners() {
        return nodes.size() == 6 ? 3 : Math.min(nodes.size(), 4);
    }

    public String type() {
        return (corners() == 3 ? "TRI" : "QUAD") + nodes.size();
    }

    public Face map(UnaryOperator<V> f) {
        return new Face(nodes.stream().map(v -> v == null ? null : f.apply(v)).toList(), minDiv);
    }

    public V point(int i) {
        if (i < nodes.size() && nodes.get(i) != null) return nodes.get(i);
        if (i == 8) return point(0).plus(point(1)).plus(point(2)).plus(point(3)).mul(.25);
        return point(i % corners()).plus(point((i + 1) % corners())).mul(.5);
    }

    public Face with(int i, V p) {
        List<V> copy = new ArrayList<>(nodes);
        copy.set(i, p);
        return new Face(copy, minDiv);
    }

    public V eval(double u, double v) {
        V a = point(0), b = point(1), c = point(2);
        if (corners() == 3) {
            double w = 1 - u - v;
            return a.mul(w * (2 * w - 1))
                    .plus(b.mul(u * (2 * u - 1)))
                    .plus(c.mul(v * (2 * v - 1)))
                    .plus(point(3).mul(4 * w * u))
                    .plus(point(4).mul(4 * u * v))
                    .plus(point(5).mul(4 * v * w));
        }
        return lagrange(
                lagrange(a, point(4), b, u),
                lagrange(point(7), point(8), point(5), u),
                lagrange(point(3), point(6), c, u),
                v);
    }

    private static V lagrange(V a, V m, V b, double t) {
        return a.mul((1 - t) * (1 - 2 * t))
                .plus(m.mul(4 * t * (1 - t)))
                .plus(b.mul(t * (2 * t - 1)));
    }

    // Bound interpolation error by pure second derivatives and the mixed derivative
    // of the tensor-product Bernstein net. On a triangle the Hessian is constant.
    public int divisions() {
        if (minDiv == 1) return 1;
        double uu = 0, vv = 0, uv = 0;
        if (corners() == 3) {
            uu = point(0).plus(point(1)).minus(point(3).mul(2)).len() * 4;
            vv = point(0).plus(point(2)).minus(point(5).mul(2)).len() * 4;
            uv = point(4).minus(point(3)).minus(point(5)).plus(point(0)).len() * 4;
        } else {
            V[][] p = {
                {point(0), point(4), point(1)},
                {point(7), point(8), point(5)},
                {point(3), point(6), point(2)}
            };
            for (V[] row : p) row[1] = control(row[0], row[1], row[2]);
            for (int i = 0; i < 3; i++) p[1][i] = control(p[0][i], p[1][i], p[2][i]);
            for (int i = 0; i < 3; i++) {
                uu = Math.max(uu, p[i][0].plus(p[i][2]).minus(p[i][1].mul(2)).len() * 2);
                vv = Math.max(vv, p[0][i].plus(p[2][i]).minus(p[1][i].mul(2)).len() * 2);
            }
            for (int i = 0; i < 2; i++)
                for (int j = 0; j < 2; j++)
                    uv =
                            Math.max(
                                    uv,
                                    p[i][j].plus(p[i + 1][j + 1])
                                                    .minus(p[i + 1][j])
                                                    .minus(p[i][j + 1])
                                                    .len()
                                            * 4);
        }
        int n = minDiv;
        double bound = (uu + vv + 2 * uv) / 8;
        // The convex hull of all interpolation values also bounds a shallow displacement.
        double deviations = 0;
        if (corners() == 4) {
            Face flat = of(nodes.subList(0, 4), true);
            for (int i = 4; i < 9; i++) deviations += point(i).minus(flat.point(i)).len();
            if (deviations <= .0038 && point(0).plus(point(2)).equals(point(1).plus(point(3))))
                bound = Math.min(bound, deviations * 1.25 * 4);
        }
        while (bound / (n * n) > 4093.0 / V.S) {
            if (n >= 8 && n <= 64 && bounded(n, bound)) break;
            n *= 2;
        }
        if (n > 64) throw new IllegalArgumentException("超过最大细分 64");
        return n;
    }

    // Sample a nested grid. The Hessian bound covers the remaining distance between samples.
    private boolean bounded(int n, double bound) {
        double limit = 4093.0 / V.S - bound / (16 * n * n);
        if (limit <= 0 || corners() != 4) return false;
        double h = 1.0 / n;
        for (int i = 0; i < n; i++)
            for (int j = 0; j < n; j++) {
                double u = i * h, v = j * h;
                V a = eval(u, v), b = eval(u + h, v), c = eval(u + h, v + h), d = eval(u, v + h);
                for (int x = 0; x <= 4; x++)
                    for (int y = 0; y <= 4; y++) {
                        double r = x * .25, s = y * .25;
                        V flat =
                                a.mul(1 - Math.max(r, s))
                                        .plus(c.mul(Math.min(r, s)))
                                        .plus((r > s ? b : d).mul(Math.abs(r - s)));
                        if (eval(u + h * r, v + h * s).minus(flat).sq() > limit * limit)
                            return false;
                    }
            }
        return true;
    }

    private static V control(V a, V m, V b) {
        return m.mul(2).minus(a.plus(b).mul(.5));
    }

    public List<Tri> tessellate(int n) {
        List<Tri> result = new ArrayList<>();
        boolean tri = corners() == 3;
        for (int j = 0; j < n; j++)
            for (int i = 0; i < (tri ? n - j : n); i++) {
                double u = (double) i / n, v = (double) j / n, h = 1.0 / n;
                V a = eval(u, v).snap(), b = eval(u + h, v).snap(), d = eval(u, v + h).snap();
                if (tri) {
                    result.add(new Tri(a, b, d));
                    if (i + j + 1 < n) result.add(new Tri(b, eval(u + h, v + h).snap(), d));
                } else Mesh.quad(result, a, b, eval(u + h, v + h).snap(), d);
            }
        return result;
    }
}
