package io.finty.curvemeow.render;

import io.finty.curvemeow.decoration.SurfacePartition;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.Design;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

import java.util.*;

/**
 * Shared section vertices, with per-block spans for native light sampling and repeating UVs.
 * Neither collision meshes nor decal anchors are changed by this render-only pass.
 */
public final class SectionMesh {
    public record Vertex(V position, V normal) {}

    public record Triangle(Vertex a, Vertex b, Vertex c, String paint) {}

    public static final class Span {
        private final V offset;
        private final List<Triangle> triangles;

        private Span(V offset, List<Triangle> triangles) {
            this.offset = offset;
            this.triangles = List.copyOf(triangles);
        }

        public V offset() {
            return offset;
        }

        public List<Triangle> triangles() {
            return triangles;
        }
    }

    private final Map<BlockPos, Span> spans;
    private final int vertices, triangles;

    public Span span(BlockPos p) {
        return spans.get(p);
    }

    public int vertices() {
        return vertices;
    }

    public int triangles() {
        return triangles;
    }

    SectionMesh(SectionGeometry geometry) {
        var pool = new HashMap<Vertex, Vertex>();
        var output = new LinkedHashMap<BlockPos, Span>();
        int count = 0;
        var section = SectionPos.of(geometry.key()).origin();
        for (var patch : geometry.patches()) {
            var hidden = hidden(geometry, patch);
            for (var p : patch.members()) {
                V offset =
                        new V(
                                p.getX() - section.getX(),
                                p.getY() - section.getY(),
                                p.getZ() - section.getZ());
                var input = geometry.cells().get(p);
                var span =
                        new Builder(p, offset, patch, pool)
                                .build(input.design(), hidden.getOrDefault(p, Set.of()));
                output.put(p, span);
                count += span.triangles.size();
            }
        }
        spans = Map.copyOf(output);
        vertices = pool.size();
        triangles = count;
    }

    private static final class Builder {
        final BlockPos pos;
        final V offset;
        final SectionGeometry.Patch patch;
        final Map<Vertex, Vertex> pool;
        final List<Triangle> out = new ArrayList<>();
        final Map<V, List<V>> adjacent = new HashMap<>();

        Builder(BlockPos pos, V offset, SectionGeometry.Patch patch, Map<Vertex, Vertex> pool) {
            this.pos = pos;
            this.offset = offset;
            this.patch = patch;
            this.pool = pool;
        }

        Span build(Design design, Set<Tri> hidden) {
            var mesh = design.shape().mesh();
            for (var t : mesh.triangles()) {
                if (hidden.contains(t)) continue;
                var n = t.normal();
                for (var v : t.points()) adjacent.computeIfAbsent(v, k -> new ArrayList<>()).add(n);
            }
            if (design.decals().isEmpty()) {
                for (var t : simplify(mesh.triangles(), hidden)) {
                    add(t, t, false, null);
                    if (!mesh.solid()) add(t, t.flip(), true, null);
                }
            } else {
                for (var part : SurfacePartition.bake(design.shape(), design.decals())) {
                    add(
                            part.source(), part.back() ? part.triangle().flip() : part.triangle(),
                            part.back(),
                                    part.paint() == null ? null : part.paint().style().material());
                }
            }
            return new Span(offset, out);
        }

        void add(Tri source, Tri t, boolean back, String paint) {
            V n = source.normal();
            out.add(
                    new Triangle(
                            vertex(t.a(), n, back),
                            vertex(t.b(), n, back),
                            vertex(t.c(), n, back),
                            paint));
        }

        Vertex vertex(V v, V n, boolean back) {
            V sum = V.ZERO;
            for (var f : adjacent.getOrDefault(v, List.of())) if (f.dot(n) > .94) sum = sum.plus(f);
            var normal = patch.normal(pos, v, sum.sq() == 0 ? n : sum.unit());
            var key = new Vertex(v.plus(offset), back ? normal.mul(-1) : normal);
            return pool.computeIfAbsent(key, k -> k);
        }
    }

    // Compare the two oriented perimeters, not just area or a subset of their vertices.
    // A seam at a section boundary remains closed even if the other section is not resident.
    private static Map<BlockPos, Set<Tri>> hidden(
            SectionGeometry geometry, SectionGeometry.Patch patch) {
        var hidden = new HashMap<BlockPos, Set<Tri>>();
        for (var p : patch.members()) {
            var a = geometry.cells().get(p).design();
            if (!a.shape().mesh().solid() || !a.decals().isEmpty()) continue;
            for (int i = 0; i < 3; i++) {
                var other = p.offset(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
                if (!patch.members().contains(other)) continue;
                var b = geometry.cells().get(other).design();
                if (!b.shape().mesh().solid() || !b.decals().isEmpty()) continue;
                var left = wall(a, i, 1);
                if (left.isEmpty()) continue;
                var right = wall(b, i, 0);
                if (right.isEmpty()) continue;
                var edges = rim(left, V.ZERO, false);
                if (edges.isEmpty() || !edges.equals(rim(right, V.AXES.get(i), true))) continue;
                hidden.computeIfAbsent(p, k -> new HashSet<>()).addAll(left);
                hidden.computeIfAbsent(other, k -> new HashSet<>()).addAll(right);
            }
        }
        return hidden;
    }

    private static List<Tri> wall(Design d, int axis, int side) {
        var result = new ArrayList<Tri>();
        for (var t : d.shape().mesh().triangles()) {
            if (t.a().get(axis) == side && t.b().get(axis) == side && t.c().get(axis) == side) {
                if (t.normal().get(axis) * (side * 2 - 1) < .99999) return List.of();
                result.add(t);
            }
        }
        return result;
    }

    private static Set<Mesh.Edge> rim(List<Tri> wall, V shift, boolean flip) {
        var edges = new HashSet<Mesh.Edge>();
        for (var t : wall)
            for (var e : Mesh.edges(flip ? t.flip() : t)) {
                var edge = new Mesh.Edge(e.a().plus(shift), e.b().plus(shift));
                if (!edges.remove(edge.reverse()) && !edges.add(edge)) return Set.of();
            }
        return edges;
    }

    private record Side(Tri face, V opposite) {}

    // Remove a redundant collinear split only when the two triangles form one exact triangle.
    // Stop at block UV seams, decals, creases and unmatched edges.
    private static List<Tri> simplify(List<Tri> input, Set<Tri> hidden) {
        var list = new ArrayList<Tri>();
        for (var t : input) if (!hidden.contains(t)) list.add(t);
        for (int pass = 0; pass < 8; pass++) {
            var sides = new HashMap<Mesh.Edge, Side>();
            var used = Collections.newSetFromMap(new IdentityHashMap<Tri, Boolean>());
            var next = new ArrayList<Tri>();
            for (var t : list) {
                var points = t.points();
                for (int j = 0; j < 3; j++) {
                    var a = points.get(j);
                    var b = points.get((j + 1) % 3);
                    var c = points.get((j + 2) % 3);
                    var edge = new Mesh.Edge(a, b);
                    var other = sides.get(edge.reverse());
                    if (other != null
                            && !used.contains(other.face())
                            && t.cross().dot(other.face().cross()) > 0) {
                        var d = other.opposite();
                        Tri merged = null;
                        if (between(a, c, d)) merged = new Tri(d, b, c);
                        else if (between(b, c, d)) merged = new Tri(a, d, c);
                        if (merged != null) {
                            used.add(t);
                            used.add(other.face());
                            next.add(merged);
                            break;
                        }
                    }
                    sides.put(edge, new Side(t, c));
                }
            }
            if (used.isEmpty()) break;
            for (var t : list) if (!used.contains(t)) next.add(t);
            list = next;
        }
        return list;
    }

    private static boolean between(V p, V a, V b) {
        var x = p.minus(a);
        var y = p.minus(b);
        return x.dot(y) < 0 && x.cross(y).sq() == 0;
    }
}
