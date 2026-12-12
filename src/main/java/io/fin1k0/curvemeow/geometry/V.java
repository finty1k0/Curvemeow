package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.List;

/** Block units. Local samples use an inclusive binary lattice. */
public record V(double x, double y, double z) implements Comparable<V> {
    public static final int S = 1 << 20;
    public static final V ZERO = new V(0, 0, 0), ONE = new V(1, 1, 1);
    public static final V X = new V(1, 0, 0), Y = new V(0, 1, 0), Z = new V(0, 0, 1);
    public static final List<V> AXES = List.of(X, Y, Z);

    public V {
        if (!Double.isFinite(x + y + z)) throw new Problem("geometry.finite");
        x += 0;
        y += 0;
        z += 0; // canonicalize negative zero
    }

    public static V q(long x, long y, long z) {
        return new V((double) x / S, (double) y / S, (double) z / S).local();
    }

    public V local() {
        if (x < 0 || y < 0 || z < 0 || x > 1 || y > 1 || z > 1)
            throw new Problem("geometry.outside_cell", this);
        return this;
    }

    public long pack() {
        local();
        return Math.round(x * S) | Math.round(y * S) << 21 | Math.round(z * S) << 42;
    }

    public static V unpack(long n) {
        if (n < 0) throw new Problem("geometry.bit");
        return q(n & 2097151, (n >>> 21) & 2097151, n >>> 42);
    }

    public V snap() {
        return new V(Math.rint(x * S) / S, Math.rint(y * S) / S, Math.rint(z * S) / S);
    }

    public V floor() {
        return new V(Math.floor(x), Math.floor(y), Math.floor(z));
    }

    public V plus(V b) {
        return new V(x + b.x, y + b.y, z + b.z);
    }

    public V minus(V b) {
        return new V(x - b.x, y - b.y, z - b.z);
    }

    public V mul(double f) {
        return new V(x * f, y * f, z * f);
    }

    public V min(V b) {
        return new V(Math.min(x, b.x), Math.min(y, b.y), Math.min(z, b.z));
    }

    public V max(V b) {
        return new V(Math.max(x, b.x), Math.max(y, b.y), Math.max(z, b.z));
    }

    public double dot(V b) {
        return x * b.x + y * b.y + z * b.z;
    }

    public V cross(V b) {
        return new V(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x);
    }

    public double sq() {
        return dot(this);
    }

    public double len() {
        return Math.sqrt(sq());
    }

    public V unit() {
        return mul(1 / len());
    }

    public double get(int i) {
        return i == 0 ? x : i == 1 ? y : z;
    }

    public int compareTo(V b) {
        int c = Double.compare(x, b.x);
        if (c == 0) c = Double.compare(y, b.y);
        return c == 0 ? Double.compare(z, b.z) : c;
    }
}
