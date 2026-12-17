package io.fin1k0.curvemeow.editor;

import io.fin1k0.curvemeow.geometry.V;

import java.util.List;

/** Keyboard mode uses the same target for both buttons. All indices are block-local. */
public record VoxelCursor(V block, V index, int grid) {
    public static VoxelCursor pick(V block, V local, V normal, int grid, boolean add) {
        // Tangential coordinates on a block edge belong to the block that was hit.
        V scaled = local.mul(grid);
        V at = scaled.floor().max(V.ZERO).min(V.ONE.mul(grid - 1));
        int axis = normal.x() != 0 ? 0 : normal.y() != 0 ? 1 : 2;
        double i = Math.floor(scaled.get(axis) + normal.get(axis) * (add ? 1e-6 : -1e-6));
        at = at.plus(V.AXES.get(axis).mul(i - at.get(axis)));
        V carry = at.mul(1.0 / grid).floor();
        return new VoxelCursor(block.plus(carry), at.minus(carry.mul(grid)), grid);
    }

    public V min() {
        return block.plus(index.mul(1.0 / grid));
    }

    public record Lock(VoxelCursor cell, List<V> axes) {
        public Lock {
            axes = List.copyOf(axes);
        }

        public Lock move(int axis, int sign) {
            V next =
                    cell.index
                            .plus(axes.get(axis).mul(sign))
                            .max(V.ZERO)
                            .min(V.ONE.mul(cell.grid - 1));
            return new Lock(new VoxelCursor(cell.block, next, cell.grid), axes);
        }
    }
}
