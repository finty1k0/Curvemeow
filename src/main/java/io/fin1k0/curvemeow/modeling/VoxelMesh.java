package io.fin1k0.curvemeow.modeling;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/** Exact conversion at the editing boundary. The persisted result is an ordinary solid mesh. */
public final class VoxelMesh {
    private VoxelMesh() {}

    public static boolean resolution(int grid) {
        return grid == 2 || grid == 4 || grid == 8 || grid == 16;
    }

    /** Null represents air. A coarse brush must never quantize finer details elsewhere. */
    public static Mesh edit(Mesh base, int grid, V index, boolean add) {
        if (!resolution(grid)
                || !index.equals(index.floor())
                || !index.max(V.ZERO).min(V.ONE.mul(grid - 1)).equals(index))
            throw new Problem("voxel.index");
        int n = grid;
        if (base != null) {
            if (!base.solid()) throw new Problem("voxel.surface");
            for (Tri t : base.triangles()) {
                int axis = plane(t);
                double d = t.a().get(axis);
                while (n < 16 && d * n != Math.rint(d * n)) n *= 2;
                if (d * n != Math.rint(d * n)) throw new Problem("voxel.surface");
            }
        }
        var points = read(base, n);
        int before = points.size();
        V lo = index.mul(1.0 / grid);
        Grid.box(
                lo,
                lo.plus(V.ONE.mul(1.0 / grid)),
                1.0 / n,
                p -> {
                    if (add) points.add(p);
                    else points.remove(p);
                });
        if (points.size() == before) throw new Problem(add ? "voxel.full" : "voxel.empty");
        return points.isEmpty() ? null : build(points, n);
    }

    private static int plane(Tri t) {
        for (int i = 0; i < 3; i++)
            if (t.a().get(i) == t.b().get(i) && t.a().get(i) == t.c().get(i)) return i;
        throw new Problem("voxel.surface");
    }

    // Intersect a row once per Y/Z center. Shared triangle edges contribute one crossing
    // per plane. Tangential tessellation vertices need not themselves be on the grid.
    private static Set<V> read(Mesh mesh, int n) {
        Set<V> occupied = new HashSet<>();
        if (mesh == null) return occupied;
        if (mesh.equals(Mesh.CUBE)) {
            Grid.box(V.ZERO, V.ONE, 1.0 / n, occupied::add);
            return occupied;
        }
        var walls = mesh.triangles().stream().filter(t -> plane(t) == 0).toList();
        for (int y = 0; y < n; y++)
            for (int z = 0; z < n; z++) {
                V start = new V(-1, (y + .5) / n, (z + .5) / n);
                int crossings = 0;
                for (Tri t : walls)
                    if (Double.isFinite(t.ray(start, V.X.mul(3))))
                        crossings |= 1 << (int) (t.a().x() * n);
                boolean inside = false;
                for (int x = 0; x < n; x++) {
                    if ((crossings & (1 << x)) != 0) inside = !inside;
                    if (inside) occupied.add(new V(x, y, z).mul(1.0 / n));
                }
            }
        if (Math.abs(mesh.volume() * n * n * n - occupied.size()) > 1e-6)
            throw new Problem("voxel.surface");
        return occupied;
    }

    static Map<V, Mesh> blocks(Set<V> voxels, double step) {
        Map<V, Set<V>> grouped = new TreeMap<>();
        for (V p : voxels) {
            V cell = p.floor();
            grouped.computeIfAbsent(cell, k -> new HashSet<>()).add(p.minus(cell));
        }
        Grid.check(grouped.size() <= 128, "Maximum 128 candidate blocks");
        Map<V, Mesh> result = new TreeMap<>();
        int total = 0;
        for (var e : grouped.entrySet()) {
            Mesh mesh = build(e.getValue(), (int) (1 / step));
            total += mesh.triangles().size();
            Grid.check(total <= Body.LIMIT, "Maximum 32768 triangles per batch");
            result.put(e.getKey(), mesh);
        }
        return result;
    }

    // Greedy rectangles keep a nearly full 16^3 block well below the mesh limit.
    // Split their rims at every neighboring corner to avoid open T-junctions.
    private static Mesh build(Set<V> voxels, int n) {
        if (voxels.size() == n * n * n) return Mesh.CUBE;
        return new Mesh(triangles(voxels, n), true, 0);
    }

    static List<Tri> triangles(Set<V> voxels, int n) {
        List<List<V>> loops = new ArrayList<>();
        Set<V> corners = new HashSet<>();
        for (Facet f : Facet.shell(voxels, 1.0 / n)) {
            int u = (f.axis() + (f.sign() > 0 ? 1 : 2)) % 3;
            List<V> loop =
                    List.of(
                            f.lo(),
                            Grid.put(f.lo(), u, f.hi().get(u)),
                            f.hi(),
                            Grid.put(f.hi(), u, f.lo().get(u)));
            loops.add(loop);
            corners.addAll(loop);
        }
        List<Tri> triangles = new ArrayList<>();
        for (var loop : loops) {
            List<V> rim = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                V p = loop.get(i), d = loop.get((i + 1) % 4).minus(p);
                int length = (int) (d.len() * n);
                V step =
                        new V(Math.signum(d.x()), Math.signum(d.y()), Math.signum(d.z()))
                                .mul(1.0 / n);
                for (int j = 0; j < length; j++) {
                    V point = p.plus(step.mul(j));
                    if (corners.contains(point)) rim.add(point);
                }
            }
            if (rim.size() == 4)
                Mesh.quad(triangles, loop.get(0), loop.get(1), loop.get(2), loop.get(3));
            else {
                V center = loop.get(0).plus(loop.get(2)).mul(.5);
                for (int i = 0; i < rim.size(); i++)
                    triangles.add(new Tri(center, rim.get(i), rim.get((i + 1) % rim.size())));
            }
        }
        return triangles;
    }
}
