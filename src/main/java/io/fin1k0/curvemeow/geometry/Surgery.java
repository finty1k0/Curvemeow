package io.fin1k0.curvemeow.geometry;

import static io.fin1k0.curvemeow.geometry.Mesh.*;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.*;

/** Constrain the old boundary to the rim of a finite patch, then flood each side. */
public final class Surgery {
    private static final double EPS = 1e-10;

    public record Choice(Form result, Mesh region, V seed, boolean positive) {}

    public static List<Choice> choices(Form base, Form patch, boolean add) {
        if (!base.mesh().solid()) throw new Problem("geometry.solid");
        var choices = new ArrayList<Choice>();
        for (var choice : solve(new Body(base.mesh().triangles()), patch.mesh().triangles(), add)) {
            var kept = choice.result.triangles();
            var solid = new Mesh(kept, true, 0);
            var region = new Mesh(choice.region.triangles(), true, 0);
            if (add && region.volume() + base.mesh().volume() > 1.00000001) continue;
            if (choice.cover.isEmpty()) {
                choices.add(
                        new Choice(
                                new Form(
                                        solid,
                                        base.parts().stream()
                                                .filter(p -> kept.containsAll(p.triangles()))
                                                .toList()),
                                region,
                                choice.seed,
                                false));
                continue;
            }
            var cover = choice.cover;
            var parts = new ArrayList<Form.Part>();
            for (Form f : List.of(base, patch))
                for (var part : f.parts()) {
                    if (kept.containsAll(part.triangles())) parts.add(part);
                    else if (kept.containsAll(flip(part.triangles())))
                        parts.add(new Form.Part(part.face(), part.delta(), flip(part.triangles())));
                }
            if (patch.parts().size() == 1 && patch.parts().get(0).delta() != null) {
                var source = patch.parts().get(0);
                parts.removeIf(
                        p -> source.face().equals(p.face()) && source.delta().equals(p.delta()));
                parts.add(new Form.Part(source.face(), source.delta(), add ? cover : flip(cover)));
            }

            choices.add(new Choice(new Form(solid, parts), region, choice.seed, choice.positive));
        }
        if (choices.isEmpty()) throw new Problem("geometry.seed");
        return choices;
    }

    record Result(Body result, Body region, V seed, boolean positive, List<Tri> cover) {}

    static List<Result> solve(Body base, List<Tri> patch, boolean add) {
        List<Tri> skin = new ArrayList<>(base.triangles()), cap = new ArrayList<>(patch);
        Map<Edge, Integer> counts = new LinkedHashMap<>();
        for (Tri t : cap) {
            if (base.contains(t.center()) == add)
                throw new Problem(add ? "geometry.inside" : "geometry.outside");
            for (Edge e : edges(t))
                if (counts.merge(e.key(), 1, Integer::sum) > 2)
                    throw new Problem("geometry.manifold");
        }
        List<Edge> rim =
                counts.entrySet().stream()
                        .filter(e -> e.getValue() == 1)
                        .map(Map.Entry::getKey)
                        .toList();
        if (rim.isEmpty()) return cavity(base, cap, add);
        for (Edge e : rim) {
            insert(skin, e.a());
            insert(skin, e.b());
        }
        Set<Edge> seam = new LinkedHashSet<>();
        for (Edge e : rim) trace(skin, cap, e, seam);
        Map<Edge, List<Tri>> byEdge = index(skin);
        Set<Tri> rest = new LinkedHashSet<>(skin);
        List<List<Tri>> sides = new ArrayList<>();
        for (Edge e : seam)
            for (Tri t : byEdge.get(e))
                if (rest.contains(t)) {
                    List<Tri> side = new ArrayList<>();
                    ArrayDeque<Tri> queue = new ArrayDeque<>(List.of(t));
                    while (!queue.isEmpty()) {
                        Tri next = queue.remove();
                        if (!rest.remove(next)) continue;
                        side.add(next);
                        for (Edge edge : edges(next))
                            if (!seam.contains(edge.key())) queue.addAll(byEdge.get(edge.key()));
                    }
                    sides.add(side);
                }
        if (sides.size() != 2) throw new Problem("geometry.regions");
        List<Result> result = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            var selected = sides.get(i);
            List<Tri> boundary = new ArrayList<>(add ? flip(selected) : selected);
            List<Tri> cover = orient(boundary, cap);
            boundary.addAll(cover);
            if (boundary.stream().mapToDouble(Tri::signedVolume).sum() <= 1e-14) continue;
            List<Tri> kept = new ArrayList<>(sides.get(1 - i));
            distribute(rest, boundary, kept, add);
            Body region = new Body(boundary);
            kept.addAll(add ? cover : flip(cover));
            Body solid = new Body(kept);
            V seed = seed(region);
            if (base.contains(seed) == add) continue;
            result.add(new Result(solid, region, seed, cover.contains(cap.get(0).flip()), cover));
        }
        if (result.isEmpty() || !add && result.size() != 2) throw new Problem("geometry.seed");
        return result;
    }

    private static List<Result> cavity(Body base, List<Tri> cap, boolean add) {
        if (add) throw new Problem("geometry.join");
        if (cap.stream().mapToDouble(Tri::signedVolume).sum() < 0) cap = flip(cap);
        var ts = new ArrayList<Tri>();
        var region = new ArrayList<>(cap);
        distribute(base.triangles(), region, ts, false);
        Body removed = new Body(region);
        ts.addAll(flip(cap));
        return List.of(new Result(new Body(ts), removed, seed(removed), false, List.of()));
    }

    // Whole shells that the seam never touched include both disconnected objects and
    // cavity walls. A closed component belongs to one side, unless it intersects the
    // patch, which the resulting Body topology checks reject.
    private static void distribute(
            Collection<Tri> untouched, List<Tri> region, List<Tri> kept, boolean add) {
        if (untouched.isEmpty()) return;
        var surface = List.copyOf(region);
        var byEdge = index(List.copyOf(untouched));
        var remaining = new LinkedHashSet<>(untouched);
        while (!remaining.isEmpty()) {
            Tri first = remaining.iterator().next();
            boolean inside = Mesh.contains(surface, first.center());
            if (inside && add) throw new Problem("geometry.join");
            var dest = inside ? region : kept;
            var queue = new ArrayDeque<Tri>();
            queue.add(first);
            while (!queue.isEmpty()) {
                var t = queue.remove();
                if (!remaining.remove(t)) continue;
                dest.add(t);
                for (var edge : edges(t)) queue.addAll(byEdge.get(edge.key()));
            }
        }
    }

    private static V seed(Body region) {
        List<Tri> byArea = new ArrayList<>(region.triangles());
        byArea.sort(Comparator.comparingDouble(t -> -t.cross().sq()));
        for (Tri face : byArea)
            for (double step = .125; step >= 1.0 / V.S; step *= .5) {
                V p = face.center().minus(face.normal().mul(step)).snap();
                if (region.contains(p) && region.triangles().stream().noneMatch(t -> on(t, p)))
                    return p;
            }
        throw new Problem("geometry.thin");
    }

    public static boolean inside(Mesh m, V p) {
        return m.solid() && inside(m.triangles(), p);
    }

    static boolean inside(List<Tri> ts, V p) {
        return Mesh.contains(ts, p) && ts.stream().noneMatch(t -> on(t, p));
    }

    private static boolean on(Tri t, V p) {
        V n = t.normal();
        if (Math.abs(n.dot(p.minus(t.a()))) > EPS) return false;
        for (Edge e : edges(t))
            if (e.b().minus(e.a()).cross(p.minus(e.a())).dot(n) < -EPS) return false;
        return true;
    }

    private static Map<Edge, List<Tri>> index(List<Tri> ts) {
        Map<Edge, List<Tri>> map = new HashMap<>();
        for (Tri t : ts)
            for (Edge e : edges(t)) map.computeIfAbsent(e.key(), k -> new ArrayList<>(2)).add(t);
        return map;
    }

    private static List<Tri> orient(List<Tri> skin, List<Tri> patch) {
        Map<Edge, List<Tri>> index = index(patch);
        Set<Tri> rest = new HashSet<>(patch);
        List<Tri> out = new ArrayList<>();
        Queue<Tri> q = new ArrayDeque<>(skin);
        while (!q.isEmpty()) {
            for (Edge edge : edges(q.remove()))
                for (Tri t : index.getOrDefault(edge.key(), List.of())) {
                    if (!rest.remove(t)) continue;
                    Tri next = edges(t).contains(edge) ? t.flip() : t;
                    q.add(next);
                    out.add(next);
                }
        }
        if (!rest.isEmpty()) throw new Problem("geometry.detached");
        return out;
    }

    private static List<Tri> flip(List<Tri> triangles) {
        return triangles.stream().map(Tri::flip).toList();
    }

    private static boolean between(Edge e, V p) {
        V d = e.b().minus(e.a()), v = p.minus(e.a());
        return v.cross(d).sq() < EPS * EPS * d.sq() && v.dot(d) >= 0 && v.dot(d) <= d.sq();
    }

    private static void insert(List<Tri> skin, V p) {
        for (Tri t : skin) if (t.points().contains(p)) return;
        for (int i = 0; i < skin.size(); i++) {
            Tri t = skin.get(i);
            if (!on(t, p)) continue;
            for (Edge e : edges(t))
                if (between(e, p)) {
                    split(skin, e, p);
                    return;
                }
            skin.remove(i);
            for (Edge e : edges(t)) skin.add(new Tri(e.a(), e.b(), p));
            return;
        }
        throw new Problem("geometry.boundary", p);
    }

    private static void split(List<Tri> ts, Edge edge, V p) {
        int before = ts.size();
        if (before >= Body.LIMIT) throw new Problem("geometry.limit");
        for (int i = before - 1; i >= 0; i--) {
            Tri t = ts.get(i);
            for (Edge e : edges(t))
                if (e.key().equals(edge.key())) {
                    V c = t.a().equals(e.a()) ? t.c() : t.b().equals(e.a()) ? t.a() : t.b();
                    ts.set(i, new Tri(e.a(), p, c));
                    ts.add(new Tri(p, e.b(), c));
                    break;
                }
        }
        if (before == ts.size()) throw new Problem("geometry.shared");
    }

    // Follow a rim segment through the old triangulation. Both sides receive the same snapped
    // vertex.
    private static void trace(List<Tri> skin, List<Tri> cap, Edge segment, Set<Edge> seam) {
        V start = segment.a(), end = segment.b();
        for (int step = 0; step < 2048; step++) {
            Edge remaining = new Edge(start, end);
            V dir = end.minus(start), next = null;
            Edge crossed = null;
            double best = 2;
            for (Tri t : skin) {
                if (!t.points().contains(start)) continue;
                if (t.points().contains(end)) {
                    next = end;
                    crossed = null;
                    break;
                }
                for (V p : t.points())
                    if (!p.equals(start) && between(remaining, p)) {
                        double u = p.minus(start).dot(dir) / dir.sq();
                        if (u < best) {
                            best = u;
                            next = p;
                            crossed = null;
                        }
                    }
                for (Edge e : edges(t)) {
                    if (e.a().equals(start) || e.b().equals(start)) continue;
                    V v = e.b().minus(e.a()), n = dir.cross(v), diff = e.a().minus(start);
                    if (n.sq() < 1e-25 || Math.abs(diff.dot(n.unit())) > 1.5 / V.S) continue;
                    double u = diff.cross(v).dot(n) / n.sq(), s = diff.cross(dir).dot(n) / n.sq();
                    if (u > EPS && u < 1 - EPS && u < best && s > EPS && s < 1 - EPS) {
                        best = u;
                        next = start.plus(dir.mul(u)).snap();
                        crossed = e;
                    }
                }
            }
            if (next == null || next.equals(start)) throw new Problem("geometry.unjoined", start);
            if (crossed != null && !next.equals(crossed.a()) && !next.equals(crossed.b()))
                split(skin, crossed, next);
            seam.add(new Edge(start, next).key());
            if (next.equals(end)) return;
            split(cap, remaining, next);
            start = next;
        }
        throw new Problem("geometry.iterations");
    }
}
