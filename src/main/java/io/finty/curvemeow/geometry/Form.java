package io.finty.curvemeow.geometry;

import io.finty.curvemeow.diagnostic.Problem;

import java.util.*;

/** Parts retain editable source data. Unbound triangles are already baked. */
public record Form(Mesh mesh, List<Part> parts) {
    public record Part(Face face, V delta, List<Tri> triangles) {
        public Part {
            triangles = List.copyOf(triangles);
        }
    }

    public Form {
        parts = List.copyOf(parts);
    }

    public Form(Mesh mesh) {
        this(mesh, List.of());
    }

    public static Form patch(List<Face> faces) {
        List<Part> parts = new ArrayList<>();
        return new Form(new Mesh(tessellate(faces, parts), false, 0), parts);
    }

    static List<Tri> tessellate(List<Face> faces, List<Part> parts) {
        return tessellate(faces, parts, null);
    }

    static List<Tri> tessellate(List<Face> faces, List<Part> parts, FaceTrace trace) {
        if (faces.isEmpty() || faces.size() > 64) throw new Problem("geometry.count");
        int n = faces.stream().mapToInt(Face::divisions).max().orElseThrow();
        List<Tri> all = new ArrayList<>();
        Map<Mesh.Edge, V> shared = new HashMap<>();
        for (Face f : faces) {
            int k = f.corners();
            for (int i = 0; i < k; i++) {
                var edge = new Mesh.Edge(f.point(i), f.point((i + 1) % k)).key();
                V mid = f.point(k + i), old = shared.put(edge, mid);
                if (old != null && !old.equals(mid)) throw new Problem("geometry.midpoint");
            }
            var tris = f.tessellate(n);
            if (trace != null) trace.tag(tris, f);
            all.addAll(tris);
            if (all.size() > 8192) throw new Problem("geometry.faces");
            if (f.minDiv() > 1) parts.add(new Part(f, null, tris));
        }
        return all;
    }
}
