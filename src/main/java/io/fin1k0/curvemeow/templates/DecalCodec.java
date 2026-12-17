package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.decoration.Decal;
import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** File-local style references. Placements are per block, never per shared shape. */
final class DecalCodec {
    static final class Writer {
        private final Map<Decal.Style, Integer> ids = new HashMap<>();

        void write(StringBuilder out, V cell, List<Decal> placements) {
            for (var d : placements) {
                int id =
                        ids.computeIfAbsent(
                                d.style(),
                                style -> {
                                    int next = ids.size() + 1;
                                    out.append(Mpd.META)
                                            .append("DECAL ")
                                            .append(next)
                                            .append(" ")
                                            .append(style.material());
                                    for (V p : style.outline()) pair(out, p);
                                    out.append('\n');
                                    return next;
                                });
                out.append(Mpd.META)
                        .append("PAINT ")
                        .append((int) cell.x())
                        .append(" ")
                        .append((int) cell.y())
                        .append(" ")
                        .append((int) cell.z())
                        .append(" ")
                        .append(id)
                        .append(" ")
                        .append(d.back() ? "B" : "F")
                        .append(" ")
                        .append(d.axis());
                pair(out, d.origin());
                for (V p : d.anchor().points()) out.append(" ").append(p.pack());
                out.append('\n');
            }
        }

        private static void pair(StringBuilder out, V p) {
            out.append(" ")
                    .append(Math.round(p.x() * V.S))
                    .append(" ")
                    .append(Math.round(p.y() * V.S));
        }
    }

    static final class Reader {
        private final Map<Integer, Decal.Style> styles = new HashMap<>();
        private final Map<V, List<Decal>> placements = new HashMap<>();
        private final Set<Integer> used = new HashSet<>();

        void read(String[] t) {
            if (t[0].equals("DECAL")) {
                if (t.length < 3 || t.length % 2 == 0 || t.length > 3 + 2 * Decal.POINTS)
                    throw new Problem("decal.data");
                List<V> points = new ArrayList<>();
                for (int i = 3; i < t.length; i += 2) points.add(pair(t, i));
                int id = Integer.parseInt(t[1]);
                if (id < 1 || styles.put(id, new Decal.Style(t[2], points)) != null)
                    throw new Problem("decal.data");
            } else {
                if (t.length != 12 || !(t[5].equals("B") || t[5].equals("F")))
                    throw new Problem("decal.data");
                V cell =
                        new V(
                                Integer.parseInt(t[1]),
                                Integer.parseInt(t[2]),
                                Integer.parseInt(t[3]));
                int id = Integer.parseInt(t[4]);
                var style = styles.get(id);
                var list = placements.computeIfAbsent(cell, k -> new ArrayList<>());
                if (style == null || list.size() >= Decal.LIMIT) throw new Problem("decal.data");
                used.add(id);
                var anchor = new Tri(point(t[9]), point(t[10]), point(t[11]));
                list.add(
                        new Decal(
                                anchor,
                                t[5].equals("B"),
                                Integer.parseInt(t[6]),
                                pair(t, 7),
                                style));
            }
        }

        private static V point(String s) {
            return V.unpack(Long.parseLong(s));
        }

        private static V pair(String[] t, int i) {
            return new V(Integer.parseInt(t[i]), Integer.parseInt(t[i + 1]), 0).mul(1.0 / V.S);
        }

        List<Decal> take(V cell) {
            var list = placements.remove(cell);
            return list == null ? List.of() : list;
        }

        void finish() {
            if (!placements.isEmpty() || used.size() != styles.size())
                throw new Problem("decal.data");
        }
    }
}
