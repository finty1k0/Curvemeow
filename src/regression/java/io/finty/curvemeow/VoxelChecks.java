package io.finty.curvemeow;

import static io.finty.curvemeow.BodyChecks.reject;
import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.editor.VoxelCursor;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.*;
import io.finty.curvemeow.sync.VoxelPatch;
import io.finty.curvemeow.templates.*;

import java.util.*;

final class VoxelChecks {
    static void run() {
        for (int n : new int[] {2, 4, 8, 16}) {
            V i = new V(n - 1, 0, n / 2);
            double volume = 1. / n / n / n;
            Mesh piece = VoxelMesh.edit(null, n, i, true);
            near(piece.volume(), volume);
            ok(VoxelMesh.edit(piece, n, i, false) == null);
            Mesh carved = VoxelMesh.edit(Mesh.CUBE, n, i, false);
            ok(carved.triangles().size() < 100);
            near(carved.volume(), 1 - volume);
            var saved =
                    Mpd.read(Mpd.template(new Design(new Form(carved), List.of()), false)).design();
            ok(VoxelMesh.edit(saved.shape().mesh(), n, i, true) == Mesh.CUBE);
            var request = new VoxelPatch(n, i, true);
            ok(VoxelPatch.decode(request.encode()).equals(request));
            for (V axis : V.AXES)
                for (int sign : new int[] {1, -1}) {
                    V normal = axis.mul(sign), block = V.ONE.mul(-5);
                    V point = V.ONE.plus(normal).mul(.5);
                    var inner = VoxelCursor.pick(block, point, normal, n, false);
                    var outer = VoxelCursor.pick(block, point, normal, n, true);
                    ok(inner.block().equals(block) && outer.block().equals(block.plus(normal)));
                    ok(outer.min().minus(inner.min()).equals(normal.mul(1. / n)));
                }
        }
        var hole = VoxelMesh.edit(Mesh.CUBE, 16, new V(4, 9, 6), false);
        near(hole.volume(), 1 - 1. / 4096);
        var coarse = VoxelMesh.edit(hole, 2, V.ZERO, false);
        near(coarse.volume(), .875 - 1. / 4096);
        ok(
                VoxelMesh.edit(VoxelMesh.edit(coarse, 2, V.ZERO, true), 16, new V(4, 9, 6), true)
                        == Mesh.CUBE);
        Mesh stair = Mesh.CUBE;
        for (int i = 0; i < 8; i++) stair = VoxelMesh.edit(stair, 16, new V(i, 15, 7), false);
        near(stair.volume(), 1 - 8. / 4096);
        for (int i = 0; i < 8; i++) stair = VoxelMesh.edit(stair, 16, new V(i, 15, 7), true);
        ok(stair == Mesh.CUBE);
        reject(() -> VoxelMesh.edit(Mesh.CUBE, 4, V.ZERO, true));
        reject(() -> VoxelMesh.edit(null, 4, V.ZERO, false));
        reject(() -> VoxelMesh.edit(Mesh.RAMP, 4, V.ZERO, false));
        reject(() -> VoxelMesh.edit(Mesh.box(V.ZERO, new V(.03125, 1, 1)), 8, V.ZERO, false));
        reject(() -> VoxelMesh.edit(Mesh.CUBE, 8, new V(-1, 0, 0), false));
        reject(() -> VoxelMesh.edit(Mesh.CUBE, 64, V.ZERO, false));
        reject(() -> VoxelPatch.decode("- 16 0 0 0 ignore"));
        reject(() -> VoxelPatch.decode("+ 3 1 1 1"));
        System.out.println("VOXEL LATTICE, MESH, CURSOR AND MPD PASS");
    }
}
