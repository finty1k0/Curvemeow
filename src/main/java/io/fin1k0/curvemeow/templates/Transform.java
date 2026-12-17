package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Signed permutations about the cell center. */
public record Transform(int orientation, boolean mirror) {
    public V apply(V p) {
        V center = V.ONE.mul(.5), v = p.minus(center);
        if (mirror) v = new V(-v.x(), v.y(), v.z());
        int axis = orientation / 4;
        v =
                switch (axis) {
                    case 1 -> new V(v.x(), -v.y(), -v.z());
                    case 2 -> new V(v.y(), -v.x(), v.z());
                    case 3 -> new V(-v.y(), v.x(), v.z());
                    case 4 -> new V(v.x(), -v.z(), v.y());
                    case 5 -> new V(v.x(), v.z(), -v.y());
                    default -> v;
                };
        for (int i = 0; i < orientation % 4; i++) v = new V(-v.z(), v.y(), v.x());
        return v.plus(center);
    }

    private Tri triangle(Tri t) {
        return (mirror ? t.flip() : t).map(this::apply);
    }

    private Form form(Form f) {
        var mesh = f.mesh();
        List<Form.Part> parts = new ArrayList<>();
        for (var part : f.parts()) {
            V delta = part.delta();
            Face face;
            if (delta == null) face = part.face().map(this::apply);
            else {
                V offset = delta;
                Face world = part.face().map(v -> apply(v.minus(offset)));
                V anchor =
                        world.nodes().stream()
                                .filter(Objects::nonNull)
                                .reduce(V::min)
                                .orElseThrow()
                                .floor();
                face = world.map(v -> v.minus(anchor));
                delta = anchor.mul(-1);
            }
            parts.add(
                    new Form.Part(
                            face, delta, part.triangles().stream().map(this::triangle).toList()));
        }
        return new Form(
                new Mesh(
                        mesh.triangles().stream().map(this::triangle).toList(),
                        mesh.solid(),
                        mesh.thickness()),
                parts);
    }

    public Design apply(Design d) {
        return new Design(
                form(d.shape()),
                d.history().stream()
                        .map(s -> new Design.Step(s.add(), form(s.patch()), apply(s.seed())))
                        .toList(),
                d.decals().stream()
                        .map(p -> p.transform(this::apply, triangle(p.anchor())))
                        .toList());
    }
}
