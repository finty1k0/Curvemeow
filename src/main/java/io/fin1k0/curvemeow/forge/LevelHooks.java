package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.core.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

public interface LevelHooks extends LevelAccessor {
    @Override
    default boolean noCollision(Entity entity, AABB a) {
        return LevelAccessor.super.noCollision(entity, a)
                && !Physics.occupied((Level) (Object) this, a);
    }

    @Override
    default BlockHitResult clipWithInteractionOverride(
            Vec3 start, Vec3 end, BlockPos p, VoxelShape shape, BlockState state) {
        var cell = Cells.matching(this, p, state);
        if (cell == null)
            return LevelAccessor.super.clipWithInteractionOverride(start, end, p, shape, state);
        V s = Coordinates.v(start).minus(Coordinates.v(p)), d = Coordinates.v(end.subtract(start));
        double nearest = Double.POSITIVE_INFINITY;
        Tri hit = null;
        for (Tri t : cell.mesh().triangles()) {
            double time = t.ray(s, d);
            if (time < nearest) {
                nearest = time;
                hit = t;
            }
        }
        if (hit == null) {
            return null;
        }
        V n = hit.normal();
        if (n.dot(d) > 0) n = n.mul(-1);
        return new BlockHitResult(
                start.lerp(end, nearest),
                Direction.getNearest(n.x(), n.y(), n.z()),
                p.immutable(),
                false);
    }
}
