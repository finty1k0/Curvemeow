package io.fin1k0.curvemeow.modeling;

import io.fin1k0.curvemeow.geometry.V;

import java.util.Collection;

final class Grid {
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
