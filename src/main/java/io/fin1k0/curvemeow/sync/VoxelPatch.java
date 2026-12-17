package io.fin1k0.curvemeow.sync;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.V;
import io.fin1k0.curvemeow.modeling.VoxelMesh;

/** One operation in an existing versioned cell. The server owns geometry and material. */
public record VoxelPatch(int grid, V index, boolean add) {
    public String encode() {
        return (add ? "+" : "-")
                + " "
                + grid
                + " "
                + (int) index.x()
                + " "
                + (int) index.y()
                + " "
                + (int) index.z();
    }

    public static VoxelPatch decode(String text) {
        if (text.length() > 20 || !text.matches("[+-]( [0-9]{1,2}){4}"))
            throw new Problem("voxel.index");
        String[] s = text.split(" ");
        int grid = Integer.parseInt(s[1]);
        if (!VoxelMesh.resolution(grid)) throw new Problem("voxel.index");
        return new VoxelPatch(
                grid,
                new V(Integer.parseInt(s[2]), Integer.parseInt(s[3]), Integer.parseInt(s[4])),
                s[0].equals("+"));
    }
}
