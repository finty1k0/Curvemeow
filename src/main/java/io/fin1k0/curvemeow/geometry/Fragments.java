package io.fin1k0.curvemeow.geometry;

import java.util.*;

/**
 * Source and delta are relative to the same integer anchor. Clip before translating to local
 * coordinates.
 */
public final class Fragments {
    public static Map<V, Form> split(Face source) {
        Map<V, List<Tri>> cells = new TreeMap<>();
        for (Tri t : source.tessellate(source.divisions())) {
            V lo = t.a().min(t.b()).min(t.c()).floor();
            V hi = t.a().max(t.b()).max(t.c()).floor();
            if (hi.minus(lo).len() > 16 || lo.len() > 32 || hi.len() > 32)
                throw new IllegalArgumentException("曲面跨度过大");
            for (double x = lo.x(); x <= hi.x(); x++)
                for (double y = lo.y(); y <= hi.y(); y++)
                    for (double z = lo.z(); z <= hi.z(); z++) {
                        V d = new V(x, y, z);
                        List<V> polygon = t.points();
                        for (int axis = 0; axis < 3; axis++) {
                            polygon = clip(polygon, axis, d.get(axis), 1);
                            polygon = clip(polygon, axis, d.get(axis) + 1, -1);
                        }
                        List<V> p =
                                polygon.stream()
                                        .map(V::snap)
                                        .map(a -> a.minus(d))
                                        .distinct()
                                        .toList();
                        for (int i = 2; i < p.size(); i++) {
                            if (p.get(i - 1).minus(p.get(0)).cross(p.get(i).minus(p.get(0))).sq()
                                    == 0) continue;
                            cells.computeIfAbsent(d, k -> new ArrayList<>())
                                    .add(new Tri(p.get(0), p.get(i - 1), p.get(i)));
                            if (cells.size() > 64) throw new IllegalArgumentException("跨格超过 64 格");
                        }
                    }
        }
        Map<V, Form> result = new TreeMap<>();
        cells.forEach(
                (d, ts) ->
                        result.put(
                                d,
                                new Form(
                                        new Mesh(ts, false, 0),
                                        List.of(new Form.Part(source, d, ts)))));
        return result;
    }

    private static List<V> clip(List<V> p, int axis, double edge, int sign) {
        if (p.isEmpty()) return p;
        List<V> out = new ArrayList<>();
        V prev = p.get(p.size() - 1);
        for (V cur : p) {
            double a = (prev.get(axis) - edge) * sign, b = (cur.get(axis) - edge) * sign;
            if (a * b < 0) {
                V low = a < 0 ? prev : cur, high = a < 0 ? cur : prev;
                if (low.get(axis) > high.get(axis)) {
                    V tmp = low;
                    low = high;
                    high = tmp;
                }
                V point =
                        low.plus(
                                high.minus(low)
                                        .mul(
                                                (edge - low.get(axis))
                                                        / (high.get(axis) - low.get(axis))));
                out.add(point.plus(V.AXES.get(axis).mul(edge - point.get(axis))));
            }
            if (b >= 0) out.add(cur);
            prev = cur;
        }
        return out;
    }

    public static Face join(Map<V, Form> pieces) {
        Form.Part first = pieces.values().iterator().next().parts().get(0);
        Map<V, Form> expected = split(first.face());
        if (!pieces.keySet().equals(expected.keySet()))
            throw new IllegalArgumentException("缺片或重复格 " + expected.keySet());
        expected.forEach(
                (d, f) -> {
                    Form actual = pieces.get(d);
                    if (!f.parts().get(0).face().equals(actual.parts().get(0).face())
                            || !d.equals(actual.parts().get(0).delta())
                            || !new HashSet<>(f.mesh().triangles())
                                    .equals(new HashSet<>(actual.mesh().triangles())))
                        throw new IllegalArgumentException("分片冲突 " + d);
                });
        return first.face();
    }
}
