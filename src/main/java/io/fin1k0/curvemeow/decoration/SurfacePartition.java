package io.fin1k0.curvemeow.decoration;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Render-only polygons, never quantized back onto the physical Mesh lattice. */
public final class SurfacePartition {
    public record Piece(Tri source, Tri triangle, boolean back, Decal paint) {}

    private static final int MAX_PIECES = 32768;
    private final List<Piece> result = new ArrayList<>();
    private int budget = 2_000_000;

    public static List<Piece> bake(Form form, List<Decal> decals) {
        var out = new SurfacePartition();
        var faces = new Surfaces(form);
        Map<Set<Tri>, List<Decal>> layers = new IdentityHashMap<>();
        for (int i = decals.size() - 1; i >= 0; i--) {
            var d = decals.get(i);
            layers.computeIfAbsent(faces.face(d.anchor()), k -> new ArrayList<>()).add(d);
        }
        for (Tri t : form.mesh().triangles()) {
            var stack = layers.getOrDefault(faces.face(t), List.of());
            out.paint(t, false, stack);
            if (!form.mesh().solid()) out.paint(t, true, stack);
        }
        return List.copyOf(out.result);
    }

    /**
     * Reattach only surviving surface regions, including faces retriangulated by a cut. Compute
     * correspondence once per painted component, independent of layer count.
     */
    public static List<Decal> rebind(Form before, Form after, List<Decal> layers) {
        if (layers.isEmpty() || before.equals(after)) return layers;
        var old = new Surfaces(before);
        var next = new Surfaces(after);
        var anchors = new IdentityHashMap<Set<Tri>, List<Tri>>();
        var kept = new ArrayList<Decal>();
        for (var d : layers) {
            if (d.back() && after.mesh().solid()) continue;
            var matches =
                    anchors.computeIfAbsent(
                            old.face(d.anchor()),
                            face -> {
                                var found = new ArrayList<Tri>();
                                Set<Set<Tri>> seen =
                                        Collections.newSetFromMap(new IdentityHashMap<>());
                                for (Tri t : after.mesh().triangles()) {
                                    var component = next.face(t);
                                    if (seen.contains(component)) continue;
                                    if (face.contains(t)
                                            || face.stream().anyMatch(t::overlapsSurface)) {
                                        seen.add(component);
                                        found.add(t);
                                    }
                                }
                                return found;
                            });
            for (Tri t : matches) {
                var moved = new Decal(t, d.back(), d.axis(), d.origin(), d.style());
                if (d.style().outline().isEmpty()
                        || !SurfacePartition.coverage(next.face(t), moved).isEmpty())
                    kept.add(moved);
            }
        }
        return List.copyOf(kept);
    }

    static List<Tri> coverage(Set<Tri> face, Decal d) {
        var out = new SurfacePartition();
        for (Tri t : face) out.paint(t, d.back(), List.of(d));
        return out.result.stream().filter(p -> p.paint() != null).map(Piece::triangle).toList();
    }

    private void paint(Tri source, boolean back, List<Decal> stack) {
        if (stack.isEmpty()) {
            emit(source, back, source.points(), null);
            return;
        }
        List<List<V>> remaining = List.of(source.points());
        for (var d : stack) {
            if (d.back() != back) continue;
            if (d.style().outline().isEmpty()) {
                for (var poly : remaining) emit(source, back, poly, d);
                return;
            }
            List<List<V>> next = new ArrayList<>();
            for (var poly : remaining) {
                var pieces = split(poly, d);
                int before = result.size(), mark = next.size();
                for (var part : pieces) {
                    V center = V.ZERO;
                    for (V p : part) center = center.plus(p);
                    if (d.covers(center.mul(1.0 / part.size()))) emit(source, back, part, d);
                    else next.add(part);
                }
                // A miss must not fragment the host or increase the cost of lower layers.
                if (before == result.size() && pieces.size() > 1) {
                    next.subList(mark, next.size()).clear();
                    next.add(poly);
                }
            }
            remaining = next;
            if (remaining.isEmpty()) return;
        }
        for (var poly : remaining) emit(source, back, poly, null);
    }

    // Each projected boundary splits convex pieces into two convex halves. Skip
    // separating lines and segments whose projections miss the polygon. This also handles
    // re-entrant corners.
    private List<List<V>> split(List<V> poly, Decal d) {
        var loop = d.style().outline();
        List<List<V>> parts = List.of(poly);
        for (int i = 0; i < loop.size(); i++) {
            V a = loop.get(i), b = loop.get((i + 1) % loop.size());
            List<List<V>> next = new ArrayList<>();
            for (var part : parts) {
                if ((budget -= part.size()) < 0) throw new Problem("decal.limit");
                cut(part, d, a, b, next);
            }
            parts = next;
        }
        return parts;
    }

    private static void cut(List<V> poly, Decal d, V a, V b, List<List<V>> out) {
        V ab = b.minus(a);
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        boolean left = false, right = false;
        double[] dist = new double[poly.size()];
        for (int i = 0; i < poly.size(); i++) {
            V q = d.local(poly.get(i));
            double x = q.minus(a).dot(ab);
            min = Math.min(min, x);
            max = Math.max(max, x);
            double s = Decal.side(a, b, q);
            dist[i] = Math.abs(s) < 1e-14 ? 0 : s;
            left |= dist[i] > 0;
            right |= dist[i] < 0;
        }
        if (!left || !right || min >= ab.sq() || max <= 0) {
            out.add(poly);
            return;
        }
        var pos = new ArrayList<V>();
        var neg = new ArrayList<V>();
        for (int i = 0; i < poly.size(); i++) {
            int j = (i + 1) % poly.size();
            V p = poly.get(i), q = poly.get(j);
            if (dist[i] >= 0) pos.add(p);
            if (dist[i] <= 0) neg.add(p);
            if (dist[i] * dist[j] < 0) {
                // Symmetric interpolation gives the same point on a reversed shared edge.
                V hit =
                        p.mul(Math.abs(dist[j]))
                                .plus(q.mul(Math.abs(dist[i])))
                                .mul(1 / (Math.abs(dist[i]) + Math.abs(dist[j])));
                pos.add(hit);
                neg.add(hit);
            }
        }
        out.add(pos);
        out.add(neg);
    }

    private void emit(Tri source, boolean back, List<V> poly, Decal paint) {
        for (int i = 1; i + 1 < poly.size(); i++) {
            V a = poly.get(0), b = poly.get(i), c = poly.get(i + 1);
            if (b.minus(a).cross(c.minus(a)).dot(source.cross()) <= 0) continue;
            if (result.size() >= MAX_PIECES) throw new Problem("decal.limit");
            result.add(new Piece(source, new Tri(a, b, c), back, paint));
        }
    }
}
