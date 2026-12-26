package io.finty.curvemeow.modeling;

import static io.finty.curvemeow.modeling.Grid.*;
import static io.finty.curvemeow.modeling.VoxelGeometry.*;

import io.finty.curvemeow.geometry.*;

import java.util.*;

/** Build, replay and partition one object in local block units. No world or project state. */
public final class Modeling {
    public static Body initial(V size, double g, Set<V> voxels, Profile profile) {
        validate(size, g, voxels);
        V lo = min(voxels), hi = max(voxels).plus(V.ONE.mul(g)), d = hi.minus(lo);
        if (profile == null && voxels.size() * g * g * g == d.x() * d.y() * d.z())
            return Body.box(lo, hi);
        if (g < .25 && profile == null) return new Body(VoxelMesh.triangles(voxels, (int) (1 / g)));
        var solid = new Solid(V.ZERO, profile == null ? null : profile.surface());
        var cells = VoxelGeometry.candidates(size, g, voxels, profile);
        check(
                (long) cells.size() * (profile == null ? 1 : profile.slices(g)) <= 65536,
                "Too many base prisms");
        for (V p : cells) VoxelGeometry.voxel(solid, p, g, profile, voxels.contains(p));
        return new Body(solid.triangles(), solid.sources);
    }

    private static void bounds(V size, V p) {
        check(
                p.min(V.ZERO).equals(V.ZERO) && p.max(size).equals(size) && p.snap().equals(p),
                "Patch outside workspace or off lattice");
    }

    public static Body apply(V size, Body body, Step step) {
        bounds(size, step.seed());
        for (var f : step.faces()) for (V p : f.nodes()) if (p != null) bounds(size, p);
        Body next = body.edit(step.add(), step.faces(), step.seed());
        for (Tri t : next.triangles()) for (V p : t.points()) bounds(size, p);
        return next;
    }

    public static final int MAX_STEPS = 128;

    private static void validate(V size, double grid, Set<V> voxels) {
        check(
                grid == 1 || grid == .5 || grid == .25 || grid == .125 || grid == .0625,
                "Invalid voxel grid");
        check(!voxels.isEmpty() && voxels.size() <= 8192, "Expected 1..8192 voxels");
        for (V p : voxels) {
            bounds(size, p);
            bounds(size, p.plus(V.ONE.mul(grid)));
            check(p.mul(1 / grid).floor().mul(grid).equals(p), "Off-grid voxel");
        }
    }

    public static Body replay(
            V size, double grid, Set<V> voxels, Profile profile, List<Step> steps) {
        check(steps.size() <= MAX_STEPS, "Maximum 128 steps per solid");
        Body body = initial(size, grid, voxels, profile);
        for (Step step : steps) body = apply(size, body, step);
        return body;
    }

    /** Unedited voxels and profiles can be compiled locally without building a global skin. */
    public static Map<V, Mesh> blocks(V size, double g, Set<V> voxels, Profile f) {
        return indexed(size, g, voxels, f).cells();
    }

    public static BodyPartition.Parts indexed(V size, double g, Set<V> voxels, Profile f) {
        validate(size, g, voxels);
        if (g < .25 && f == null)
            return new BodyPartition.Parts(VoxelMesh.blocks(voxels, g), Map.of());
        var sources = new TreeMap<V, Face>();
        Face surface = f == null ? null : f.surface();
        Map<V, Mesh> out = new TreeMap<>();
        int total = 0;
        Set<V> candidates = candidates(size, g, voxels, f);
        Map<V, List<V>> blocks = new TreeMap<>();
        for (V p : candidates) blocks.computeIfAbsent(p.floor(), k -> new ArrayList<>()).add(p);
        check(blocks.size() <= 128, "Maximum 128 candidate blocks");
        for (var cell : blocks.entrySet()) {
            V key = cell.getKey();
            if (Thread.currentThread().isInterrupted())
                throw new IllegalStateException("Cancelled");
            boolean cut = f != null && cell.getValue().stream().anyMatch(p -> f.touches(p, g));
            Mesh mesh;
            try {
                if (!cut && cell.getValue().size() * g * g * g == 1) mesh = Mesh.CUBE;
                else {
                    Solid solid = new Solid(key, surface);
                    for (V p : cell.getValue())
                        voxel(solid, p, g, cut ? f : null, voxels.contains(p));
                    mesh = solid.build();
                    if (mesh != null && mesh != Mesh.CUBE && !solid.sources.isEmpty())
                        sources.put(key, surface);
                }
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("At " + key + " / " + ex.getMessage());
            }
            if (mesh == null) continue;
            total += mesh.triangles().size();
            check(total <= 32768, "Maximum 32768 triangles per batch");
            out.put(key, mesh);
        }
        return new BodyPartition.Parts(
                Collections.unmodifiableMap(out), Collections.unmodifiableMap(sources));
    }
}
