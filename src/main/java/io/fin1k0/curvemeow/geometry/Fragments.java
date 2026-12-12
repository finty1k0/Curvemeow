package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;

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
                throw new Problem("geometry.span");
            for (double x = lo.x(); x <= hi.x(); x++)
                for (double y = lo.y(); y <= hi.y(); y++)
                    for (double z = lo.z(); z <= hi.z(); z++) {
                        V d = new V(x, y, z);
                        List<V> p = GridClip.local(t, d);
                        for (int i = 2; i < p.size(); i++) {
                            if (p.get(i - 1).minus(p.get(0)).cross(p.get(i).minus(p.get(0))).sq()
                                    == 0) continue;
                            cells.computeIfAbsent(d, k -> new ArrayList<>())
                                    .add(new Tri(p.get(0), p.get(i - 1), p.get(i)));
                            if (cells.size() > 64) throw new Problem("geometry.blocks");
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

    private static Set<Set<V>> topology(Mesh mesh) {
        Set<Set<V>> result = new HashSet<>();
        for (Tri t : mesh.triangles()) result.add(Set.copyOf(t.points()));
        return result;
    }

    public static Face join(Map<V, Form> pieces) {
        Form.Part first = pieces.values().iterator().next().parts().get(0);
        Map<V, Form> expected = split(first.face());
        if (!pieces.keySet().equals(expected.keySet()))
            throw new Problem("geometry.fragments", expected.keySet());
        expected.forEach(
                (d, f) -> {
                    Form actual = pieces.get(d);
                    if (!f.parts().get(0).face().equals(actual.parts().get(0).face())
                            || !d.equals(actual.parts().get(0).delta())
                            || !topology(f.mesh()).equals(topology(actual.mesh())))
                        throw new Problem("geometry.conflict", d);
                });
        return first.face();
    }
}
