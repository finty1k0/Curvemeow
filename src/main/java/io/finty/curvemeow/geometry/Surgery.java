package io.finty.curvemeow.geometry;

import static io.finty.curvemeow.geometry.Mesh.*;

import io.finty.curvemeow.diagnostic.Problem;

import java.util.*;

/** Constrain the old boundary to the actual edges of a finite patch. */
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
        return solve(base, patch, add, new FaceTrace(base));
    }

    static List<Result> solve(Body base, List<Tri> patch, boolean add, FaceTrace sources) {
        List<Tri> skin = new ArrayList<>(base.triangles()), cap = new ArrayList<>(patch);
        for (Tri t : cap)
            if (base.contains(t.center()) == add)
                throw new Problem(add ? "geometry.inside" : "geometry.outside");
        PatchJunctions.conform(cap, sources);
        // Even a shared edge can lie on the skin, e.g. the bottom of a V-shaped cut.
        // Leave free edges open instead of extending them to the boundary.
        Map<V, Boolean> surface = new HashMap<>();
        var seams = new LinkedHashSet<Edge>();
        for (Tri t : cap)
            for (Edge e : edges(t)) {
                if (!surface.computeIfAbsent(e.a(), p -> onSurface(base, p))
                        || !surface.computeIfAbsent(e.b(), p -> onSurface(base, p))) continue;
                seams.add(e.key());
            }
        var rim = new LinkedHashSet<Edge>();
        for (Edge e : seams) {
            if (!onSurface(base, e.a().plus(e.b()).mul(.5))) continue;
            insert(skin, e.a(), sources);
            insert(skin, e.b(), sources);
            rim.add(e);
        }
        Map<V, Set<V>> neighbors = new HashMap<>();
        for (Tri t : skin)
            for (Edge e : edges(t))
                neighbors.computeIfAbsent(e.a(), k -> new LinkedHashSet<>()).add(e.b());
        for (Edge e : seams) if (followSkin(neighbors, cap, e, sources)) rim.remove(e);
        for (Edge e : rim) trace(skin, cap, e, sources);
        return Regions.find(base, skin, cap, add, sources);
    }

    private static boolean onSurface(Body base, V point) {
        for (Tri t : base.triangles()) if (on(t, point)) return true;
        return false;
    }

    static V seed(Body region) {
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

    static boolean on(Tri t, V p) {
        V n = t.normal();
        if (Math.abs(n.dot(p.minus(t.a()))) > EPS) return false;
        for (Edge e : edges(t))
            if (e.b().minus(e.a()).cross(p.minus(e.a())).dot(n) < -EPS) return false;
        return true;
    }

    private static List<Tri> flip(List<Tri> triangles) {
        return triangles.stream().map(Tri::flip).toList();
    }

    private static boolean between(Edge e, V p) {
        V d = e.b().minus(e.a()), v = p.minus(e.a());
        return v.cross(d).sq() < EPS * EPS * d.sq() && v.dot(d) >= 0 && v.dot(d) <= d.sq();
    }

    private static void insert(List<Tri> skin, V p, FaceTrace sources) {
        for (Tri t : skin) if (t.points().contains(p)) return;
        for (int i = 0; i < skin.size(); i++) {
            Tri t = skin.get(i);
            if (!on(t, p)) continue;
            for (Edge e : edges(t))
                if (between(e, p)) {
                    split(skin, e, p, sources);
                    return;
                }
            skin.remove(i);
            for (Edge e : edges(t)) skin.add(sources.inherit(t, new Tri(e.a(), e.b(), p)));
            return;
        }
        throw new Problem("geometry.boundary", p);
    }

    private static void split(List<Tri> ts, Edge edge, V p, FaceTrace sources) {
        int before = ts.size();
        if (before >= Body.LIMIT) throw new Problem("geometry.limit");
        for (int i = before - 1; i >= 0; i--) {
            Tri t = ts.get(i);
            for (Edge e : edges(t))
                if (e.key().equals(edge.key())) {
                    V c = t.a().equals(e.a()) ? t.c() : t.b().equals(e.a()) ? t.a() : t.b();
                    ts.set(i, sources.inherit(t, new Tri(e.a(), p, c)));
                    ts.add(sources.inherit(t, new Tri(p, e.b(), c)));
                    break;
                }
        }
        if (before == ts.size()) throw new Problem("geometry.shared");
    }

    // A previous cut and integer grid split may both round the same seam. Prefer
    // a complete edge chain on that skin over recutting microscopic slivers.
    private static boolean followSkin(
            Map<V, Set<V>> neighbors, List<Tri> cap, Edge segment, FaceTrace sources) {
        V a = segment.a(), b = segment.b(), d = b.minus(a);
        var previous = new HashMap<V, V>();
        var queue = new ArrayDeque<V>();
        previous.put(a, a);
        queue.add(a);
        while (!queue.isEmpty()) {
            V from = queue.remove();
            for (V p : neighbors.getOrDefault(from, Set.of())) {
                if (previous.containsKey(p) || p.minus(from).dot(d) <= 0) continue;
                V v = p.minus(a);
                if (v.dot(d) > d.sq() || v.cross(d).sq() > 2.25 * d.sq() / (V.S * (double) V.S))
                    continue;
                previous.put(p, from);
                if (p.equals(b)) {
                    for (V end = b; !previous.get(end).equals(a); end = previous.get(end))
                        split(cap, new Edge(a, end), previous.get(end), sources);
                    return true;
                }
                queue.add(p);
            }
        }
        return false;
    }

    // Follow a rim segment through the old triangulation. Both sides receive the same snapped
    // vertex.
    private static void trace(List<Tri> skin, List<Tri> cap, Edge segment, FaceTrace sources) {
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
                split(skin, crossed, next, sources);
            if (next.equals(end)) return;
            split(cap, remaining, next, sources);
            start = next;
        }
        throw new Problem("geometry.iterations");
    }
}
