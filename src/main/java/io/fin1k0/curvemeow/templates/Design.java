package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.decoration.Decal;
import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

public record Design(Form shape, List<Step> history, List<Decal> decals) {
    public Design(Form shape, List<Step> history) {
        this(shape, history, List.of());
    }

    public Design withDecals(List<Decal> next) {
        return new Design(shape, history, next);
    }

    public Design reshape(Form next, List<Step> steps) {
        return new Design(
                next,
                steps,
                io.fin1k0.curvemeow.decoration.SurfacePartition.rebind(shape, next, decals));
    }

    public static final Design CUBE = new Design(new Form(Mesh.CUBE), List.of());

    public record Step(boolean add, Form patch, V seed) {}

    public Design {
        history = List.copyOf(history);
        decals = List.copyOf(decals);
        if (decals.size() > Decal.LIMIT) throw new Problem("decal.limit");
        if (!decals.isEmpty()) {
            var triangles = new HashSet<>(shape.mesh().triangles());
            for (var d : decals)
                if (!triangles.contains(d.anchor()) || d.back() && shape.mesh().solid())
                    throw new Problem("decal.face");
        }
        if (history.size() > 128) throw new Problem("history.full");
    }

    /** MPD writes editable parts before unbound triangles. Their order can change on read. */
    public boolean sameContent(Design other) {
        if (equals(other)) return true;
        if (!decals.equals(other.decals)
                || !sameForm(shape, other.shape)
                || history.size() != other.history.size()) return false;
        for (int i = 0; i < history.size(); i++) {
            Step a = history.get(i), b = other.history.get(i);
            if (a.add != b.add || !a.seed.equals(b.seed) || !sameForm(a.patch, b.patch))
                return false;
        }
        return true;
    }

    private static boolean sameForm(Form a, Form b) {
        if (a.equals(b)) return true;
        Mesh x = a.mesh(), y = b.mesh();
        if (!a.parts().equals(b.parts())
                || x.solid() != y.solid()
                || x.thickness() != y.thickness()
                || x.triangles().size() != y.triangles().size()) return false;
        Map<Tri, Integer> counts = new HashMap<>();
        for (Tri t : x.triangles()) counts.merge(t, 1, Integer::sum);
        for (Tri t : y.triangles()) if (counts.merge(t, -1, Integer::sum) < 0) return false;
        return true;
    }

    public Design replay(List<Step> steps) {
        Form next = shape;
        int i = 0;
        for (Step step : steps) {
            i++;
            try {
                next =
                        Surgery.choices(next, step.patch, step.add).stream()
                                .filter(c -> Surgery.inside(c.region(), step.seed))
                                .findFirst()
                                .orElseThrow(() -> new Problem("history.seed"))
                                .result();
            } catch (IllegalArgumentException e) {
                throw new Problem("error.step", i, e);
            }
        }
        var combined = new ArrayList<>(history);
        combined.addAll(steps);
        return reshape(next, combined);
    }
}
