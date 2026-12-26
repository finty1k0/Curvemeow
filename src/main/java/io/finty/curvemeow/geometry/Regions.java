package io.finty.curvemeow.geometry;

import io.finty.curvemeow.diagnostic.Problem;

import java.util.*;

/**
 * Closed components of oriented half-faces. A wall reachable on both sides is internal to one
 * connected volume and must disappear from both the preview and the final solid.
 */
final class Regions {
    private final Set<Tri> contact = new LinkedHashSet<>();
    private final List<Tri> cover = new ArrayList<>();
    private final List<Tri> boundary = new ArrayList<>();
    private double volume;
    private boolean selectable;

    static List<Surgery.Result> find(
            Body base, List<Tri> skin, List<Tri> cap, boolean add, FaceTrace sources) {
        var fans = new FaceFans(skin, cap, add);
        Map<Integer, Regions> groups = new LinkedHashMap<>();
        for (int i = 0; i < skin.size(); i++) {
            var part = groups.computeIfAbsent(fans.root(i), k -> new Regions());
            Tri t = skin.get(i);
            part.contact.add(t);
            part.boundary.add(add ? t.flip() : t);
        }
        int index = skin.size();
        for (Tri t : cap) {
            int a = fans.root(index++), b = fans.root(index++);
            if (a == b) continue;
            groups.computeIfAbsent(a, k -> new Regions()).wall(t);
            groups.computeIfAbsent(b, k -> new Regions()).wall(sources.inherit(t, t.flip()));
        }
        List<Regions> outside = new ArrayList<>(), holes = new ArrayList<>();
        for (Regions part : groups.values()) {
            part.volume = part.boundary.stream().mapToDouble(Tri::signedVolume).sum();
            part.selectable = !part.cover.isEmpty() && (!add || !part.contact.isEmpty());
            if (part.volume > 1e-14) outside.add(part);
            else if (part.volume < -1e-14) holes.add(part);
        }
        // A closed cavity has a separate inward shell. Bind it to the tightest enclosing
        // region before computing seeds. Exclude its equal-volume opposite orientation.
        outside.sort(Comparator.comparingDouble(p -> p.volume));
        Map<Regions, List<Regions>> nested = new LinkedHashMap<>();
        for (var hole : holes) {
            V point = hole.boundary.get(0).center();
            for (var region : outside)
                if (region.volume > -hole.volume + 1e-14 && Mesh.contains(region.boundary, point)) {
                    nested.computeIfAbsent(region, k -> new ArrayList<>()).add(hole);
                    break;
                }
        }
        nested.forEach((region, list) -> list.forEach(region::include));
        List<Surgery.Result> results = new ArrayList<>();
        for (var part : outside) {
            if (!part.selectable) continue;
            if ((long) (results.size() + 1) * skin.size() > 1048576)
                throw new Problem("geometry.limit");
            var region = new Body(part.boundary);
            V seed = Surgery.seed(region);
            if (base.contains(seed) == add) continue;
            var kept = new ArrayList<Tri>();
            for (Tri t : skin) if (!part.contact.contains(t)) kept.add(t);
            for (Tri t : part.cover) kept.add(add ? t : sources.inherit(t, t.flip()));
            Body solid = new Body(kept, sources.retained(kept));
            if (Math.abs(solid.volume() - base.volume() - (add ? 1 : -1) * region.volume())
                    > 1e-5 * Math.max(1, base.volume())) throw new Problem("geometry.volume");
            results.add(
                    new Surgery.Result(
                            solid,
                            region,
                            seed,
                            part.cover.contains(cap.get(0).flip()),
                            part.cover));
        }
        if (results.isEmpty()) throw new Problem(add ? "geometry.join" : "geometry.regions");
        return results;
    }

    private void wall(Tri t) {
        cover.add(t);
        boundary.add(t);
    }

    private void include(Regions hole) {
        contact.addAll(hole.contact);
        cover.addAll(hole.cover);
        boundary.addAll(hole.boundary);
    }
}
