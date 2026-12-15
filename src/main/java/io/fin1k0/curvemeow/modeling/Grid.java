package io.fin1k0.curvemeow.modeling;

import io.fin1k0.curvemeow.geometry.V;

import java.util.Collection;

final class Grid {
    static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }

    static V along(int axis, double n) {
        return V.AXES.get(axis).mul(n);
    }

    static void box(V lo, V hi, double step, java.util.function.Consumer<V> visit) {
        for (double x = lo.x(); x < hi.x(); x += step)
            for (double y = lo.y(); y < hi.y(); y += step)
                for (double z = lo.z(); z < hi.z(); z += step) visit.accept(new V(x, y, z));
    }

    static V min(Collection<V> ps) {
        return ps.stream().reduce(V::min).orElseThrow();
    }

    static V max(Collection<V> ps) {
        return ps.stream().reduce(V::max).orElseThrow();
    }

    static V put(V p, int axis, double value) {
        return p.plus(V.AXES.get(axis).mul(value - p.get(axis)));
    }
}
