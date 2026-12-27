package io.finty.curvemeow;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.*;

import java.util.*;

final class PartitionChecks {
    static Map<V, Mesh> verify(Body b) {
        var parts = BodyPartition.split(b);
        double total = parts.values().stream().mapToDouble(Mesh::volume).sum();
        assert Math.abs(total - b.volume()) < 1e-5 : total + " vs " + b.volume();
        return parts;
    }

    static void run() {
        var cube = Body.box(V.ZERO, new V(3, 2, 2));
        var voxels = new TreeSet<V>();
        for (int x = 0; x < 3; x++)
            for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) voxels.add(new V(x, y, z));
        var size = new V(3, 2, 2);
        assert Facet.shell(voxels, 1).size() == 6;
        assert Modeling.blocks(size, 1, voxels, null).equals(verify(cube));
        assert Modeling.initial(size, 1, voxels, null).equals(cube);
        var full = verify(cube);
        assert full.size() == 12 && full.values().stream().allMatch(m -> m == Mesh.CUBE);
        var roof = Face.of(List.of(V.ZERO, V.Z.mul(2), new V(3, 2, 2), new V(3, 2, 0)), false);
        var ramp = verify(cube.edit(false, List.of(roof), new V(1, 1.5, 1)));
        assert ramp.size() == 10 : ramp;
        assert verify(
                        Modeling.replay(
                                size,
                                1,
                                voxels,
                                null,
                                List.of(new Step(false, List.of(roof), new V(1, 1.5, 1)))))
                .equals(ramp);
        // Concave L section swept over the X boundary.
        var loop = List.of(V.ZERO, V.Y, new V(0, 1, .5), new V(0, .5, .5), new V(0, .5, 1), V.Z);
        var concave = new ArrayList<Tri>();
        V rise = V.X.mul(2);
        for (int i = 1; i < 5; i++) {
            var t = new Tri(V.ZERO, loop.get(i), loop.get(i + 1));
            concave.add(t.flip());
            concave.add(t.map(p -> p.plus(rise)));
        }
        for (int i = 0; i < 6; i++) {
            var a = loop.get(i);
            var b = loop.get((i + 1) % 6);
            Mesh.quad(concave, a, b, b.plus(rise), a.plus(rise));
        }
        assert verify(new Body(concave)).size() == 2;
        var outer = Body.box(new V(-1, 0, 0), new V(1, 1, 1));
        var hole = Body.box(new V(-.5, .25, .25), new V(.5, .75, .75));
        var skin = new ArrayList<>(outer.triangles());
        for (Tri t : hole.triangles()) skin.add(t.flip());
        var shells = verify(new Body(skin));
        assert shells.size() == 2;
        for (Mesh mesh : shells.values()) assert Math.abs(mesh.volume() - .875) < 1e-8;
        Set<Set<V>> seam = new HashSet<>();
        shells.forEach(
                (p, m) -> {
                    for (Tri t : m.triangles()) {
                        var pts = t.map(v -> v.plus(p)).points();
                        if (pts.stream().allMatch(v -> v.x() == 0)) {
                            Set<V> tri = Set.copyOf(pts);
                            if (!seam.add(tri)) seam.remove(tri);
                        }
                    }
                });
        assert seam.isEmpty();
        var curved =
                Face.of(
                                List.of(
                                        new V(0, 1, 0),
                                        new V(0, 1, 2),
                                        new V(3, 1, 2),
                                        new V(3, 1, 0)),
                                true)
                        .with(8, new V(1.5, 1.25, 1));
        verify(cube.edit(false, List.of(curved), new V(1, 1.75, 1)));

        var joined = Assembly.join(size, ramp);
        assert Math.abs(joined.volume() - ramp.values().stream().mapToDouble(Mesh::volume).sum())
                < 1e-10;
        var half =
                Face.of(
                        List.of(new V(0, .5, 0), new V(0, .5, 1), new V(2, .5, 1), new V(2, .5, 0)),
                        false);
        var pair = Body.box(V.ZERO, new V(2, 1, 1));
        var split = verify(pair.edit(false, List.of(half), new V(.5, .75, .5)));
        assert split.size() == 2;
        var halfBody = Assembly.join(new V(2, 1, 1), split);
        assert Math.abs(halfBody.volume() - 1) < 1e-7;
        assert Math.abs(
                        Assembly.join(
                                                size,
                                                verify(
                                                        cube.edit(
                                                                false,
                                                                List.of(curved),
                                                                new V(1, 1.75, 1))))
                                        .volume()
                                - cube.edit(false, List.of(curved), new V(1, 1.75, 1)).volume())
                < 1e-6;
        var cutFace = Face.of(List.of(new V(2, 0, 0), new V(0, 2, 0), new V(0, 0, 2)), false);
        var corner = new V(.25, .25, .25);
        var cut = Body.box(V.ZERO, new V(2, 2, 2)).edit(false, List.of(cutFace), corner);
        var reconstructed = Assembly.join(new V(2, 2, 2), verify(cut));
        var refill = new ArrayList<Face>();
        for (int i = 0; i < 3; i++)
            refill.add(
                    Face.of(List.of(V.ZERO, cutFace.point(i), cutFace.point((i + 1) % 3)), false));
        assert Math.abs(reconstructed.edit(true, refill, corner).volume() - 8) < 1e-6;
        assert Math.abs(
                        Assembly.join(new V(1, 1, 2), Map.of(V.ZERO, Mesh.CUBE, V.Z, Mesh.RAMP))
                                        .volume()
                                - 1.5)
                < 1e-7;
        System.out.println("SOLID JOIN PASS");
        System.out.println("SOLID SPLIT PASS");
    }
}
