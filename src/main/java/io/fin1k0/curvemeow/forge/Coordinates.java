package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.collision.Hull;
import io.fin1k0.curvemeow.geometry.V;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

public final class Coordinates {
    private Coordinates() {}

    public static V v(org.joml.Vector3f v) {
        return new V(v.x(), v.y(), v.z());
    }

    public static V v(BlockPos p) {
        return new V(p.getX(), p.getY(), p.getZ());
    }

    public static V v(Vec3 p) {
        return new V(p.x, p.y, p.z);
    }

    public static Vec3 mc(V p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    public static Hull.Box box(AABB b) {
        return new Hull.Box(new V(b.minX, b.minY, b.minZ), new V(b.maxX, b.maxY, b.maxZ));
    }
}
