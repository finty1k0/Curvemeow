package io.fin1k0.curvemeow.modeling;

import static io.fin1k0.curvemeow.modeling.Grid.*;

import io.fin1k0.curvemeow.geometry.V;

import java.util.*;

/** Signed world-axis offsets at t=0, 1/2 and 1. Evaluated before block partitioning. */
public record Profile(Facet face, int axis, double start, double middle, double end) {
    public int normal() {
        return face.axis();
    }

    public int across() {
        return 3 - axis - normal();
    }

    public double base() {
        return face.lo().get(normal());
    }

    public double length() {
        return face.hi().get(axis) - face.lo().get(axis);
    }

    public double offset(double t) {
        return start * (1 - t) * (1 - 2 * t) + middle * 4 * t * (1 - t) + end * t * (2 * t - 1);
    }

    public double height(double x) {
        double t = Math.max(0, Math.min(1, (x - face.lo().get(axis)) / length()));
        return Math.rint((base() + offset(t)) * V.S) / V.S;
    }

    public boolean positive() {
        return start + middle + end > 0;
    }

    public boolean add() {
        return positive() == (face.sign() > 0);
    }

    public int slices(double step) {
        int n = 1;
        while (Math.abs(start + end - 2 * middle) * .5 * Math.pow(step / (length() * n), 2)
                > 1.0 / 256) n *= 2;
        return n;
    }

    public double depth() {
        double d = Math.max(Math.abs(start), Math.abs(end));
        double t = (3 * start - 4 * middle + end) / (4 * (start + end - 2 * middle));
        if (t > 0 && t < 1) d = Math.max(d, Math.abs(offset(t)));
        return positive() ? d : -d;
    }

    public void validate(V size, double grid) {
        check(axis != normal(), "Choose a tangent axis");
        double t = (3 * start - 4 * middle + end) / (4 * (start + end - 2 * middle));
        for (double value : new double[] {start, middle, end, t > 0 && t < 1 ? offset(t) : 0}) {
            check(value == 0 || (value > 0) == positive(), "Profile cannot change direction");
            check(
                    Math.abs(value) <= 16
                            && base() + value >= 0
                            && base() + value <= size.get(normal()),
                    "Profile out of workspace");
        }
        check(Math.abs(depth()) >= 1.0 / 1024, "Profile displacement too small");
        check(slices(grid) / grid <= 64, "Curve too steep for grid");
    }

    public boolean touches(V p, double grid) {
        int c = across();
        return p.get(axis) >= face.lo().get(axis)
                && p.get(axis) < face.hi().get(axis)
                && p.get(c) >= face.lo().get(c)
                && p.get(c) < face.hi().get(c)
                && p.get(normal()) < base() + Math.max(0, depth())
                && p.get(normal()) + grid > base() + Math.min(0, depth());
    }
}
