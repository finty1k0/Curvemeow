package io.fin1k0.curvemeow.geometry;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.Mesh.Edge;

import java.util.*;

/**
 * Around each undirected edge, join the two oriented faces bounding each angular sector. World skin
 * has a material side only. Each proposed divider has two sides, so a free edge connects its own
 * two sides and cannot close a region.
 */
final class FaceFans {
    private record Spoke(int forward, int reverse, V radius) {}

    private final int[] parent;
    private final Map<Edge, List<Spoke>> fans = new LinkedHashMap<>();

    FaceFans(List<Tri> skin, List<Tri> walls, boolean add) {
        parent = new int[skin.size() + 2 * walls.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (int i = 0; i < skin.size(); i++)
            register(add ? skin.get(i).flip() : skin.get(i), i, -1);
        int i = skin.size();
        for (Tri t : walls) {
            register(t, i, i + 1);
            i += 2;
        }
        fans.forEach(this::connect);
    }

    private void register(Tri t, int front, int back) {
        var points = t.points();
        int i = 0;
        for (Edge e : Mesh.edges(t)) {
            Edge key = e.key();
            V third = points.get((i + 2) % 3);
            i++;
            boolean same = key.equals(e);
            fans.computeIfAbsent(key, k -> new ArrayList<>(2))
                    .add(new Spoke(same ? front : back, same ? back : front, third));
        }
    }

    private void connect(Edge e, List<Spoke> ring) {
        if (ring.size() > 2) {
            V axis = e.b().minus(e.a()).unit();
            V u = axis.cross(ring.get(0).radius.minus(e.a())).unit();
            V v = axis.cross(u);
            ring.sort(
                    Comparator.comparingDouble(
                            s -> {
                                V n = axis.cross(s.radius.minus(e.a()));
                                return Math.atan2(n.dot(v), n.dot(u));
                            }));
        }
        Spoke last = ring.get(ring.size() - 1);
        for (Spoke next : ring) {
            if (last.reverse < 0 || next.forward < 0) {
                if (last.reverse != next.forward) throw new Problem("geometry.manifold");
            } else {
                int a = root(last.reverse), b = root(next.forward);
                if (a != b) parent[b] = a;
            }
            last = next;
        }
    }

    int root(int i) {
        while (i != parent[i]) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    static List<List<Tri>> shells(List<Tri> ts) {
        var graph = new FaceFans(ts, List.of(), false);
        Map<Integer, List<Tri>> groups = new LinkedHashMap<>();
        for (int i = 0; i < ts.size(); i++)
            groups.computeIfAbsent(graph.root(i), k -> new ArrayList<>()).add(ts.get(i));
        return List.copyOf(groups.values());
    }
}
