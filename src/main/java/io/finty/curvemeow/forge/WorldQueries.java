package io.finty.curvemeow.forge;

import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.templates.Design;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

public final class WorldQueries {
    private WorldQueries() {}

    public static String dim(Level l) {
        return l.dimension().location().toString();
    }

    public static Design current(Level l, BlockPos p) {
        var cell = Cells.get(l, p);
        return cell == null ? Design.CUBE : cell.design();
    }

    public static BlockPos pos(V v) {
        return new BlockPos((int) v.x(), (int) v.y(), (int) v.z());
    }
}
