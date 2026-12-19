package io.finty.curvemeow.modeling;

import io.finty.curvemeow.geometry.*;

import java.util.*;

public record Step(boolean add, List<Face> faces, V seed) {
    public Step {
        faces = List.copyOf(faces);
        Objects.requireNonNull(seed);
    }

    public Step move(V d) {
        return new Step(add, faces.stream().map(f -> f.map(p -> p.plus(d))).toList(), seed.plus(d));
    }
}
