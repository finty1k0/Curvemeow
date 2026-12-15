package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.modeling.Assembly;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.*;

/** Inclusive, canonical corners. Both sides enumerate the same complete read set. */
public record Selection(BlockPos min, BlockPos max) {
    public Selection {
        min = min.immutable();
        max = max.immutable();
        V extent = Cells.v(max).minus(Cells.v(min)).plus(V.ONE);
        if (extent.x() < 1
                || extent.y() < 1
                || extent.z() < 1
                || extent.len() > 20
                || extent.x() * extent.y() * extent.z() > 128
                || min.equals(max)) throw new Problem("edit.volume_size");
    }

    public static Selection between(BlockPos a, BlockPos b) {
        V x = Cells.v(a), y = Cells.v(b);
        return new Selection(WorldQueries.pos(x.min(y)), WorldQueries.pos(x.max(y)));
    }

    public V size() {
        return Cells.v(max).minus(Cells.v(min)).plus(V.ONE);
    }

    public boolean contains(BlockPos p) {
        return p.getX() >= min.getX()
                && p.getX() <= max.getX()
                && p.getY() >= min.getY()
                && p.getY() <= max.getY()
                && p.getZ() >= min.getZ()
                && p.getZ() <= max.getZ();
    }

    public List<BlockPos> positions() {
        return BlockPos.betweenClosedStream(min, max).map(BlockPos::immutable).toList();
    }

    public List<Wire.Target> versions(Level level) {
        return positions().stream().map(p -> Wire.Target.at(level, p)).toList();
    }

    public Body read(Level level) {
        Map<V, Mesh> cells = new TreeMap<>();
        for (BlockPos p : positions()) {
            if (!level.hasChunkAt(p)
                    || Cells.of(level).epoch(net.minecraft.world.level.ChunkPos.asLong(p)) == 0)
                throw new Problem("edit.missing");
            var state = level.getBlockState(p);
            if (state.is(Blocks.AIR)) continue;
            if (!Cells.allowed(state.getBlock()))
                throw new Problem("edit.material", p.toShortString());
            cells.put(Cells.v(p.subtract(min)), WorldQueries.current(level, p).shape().mesh());
        }
        return Assembly.join(size(), cells);
    }

    public List<Body.Choice> choices(Body body, List<Face> faces, boolean add) {
        V extent = size();
        for (var face : faces) for (var p : face.nodes()) if (p != null) inside(extent, p);
        var options = body.choices(add, faces);
        for (var choice : options)
            for (Tri t : choice.region().triangles()) for (V p : t.points()) inside(extent, p);
        return options;
    }

    private static void inside(V size, V p) {
        if (!p.max(V.ZERO).min(size).equals(p)) throw new Problem("edit.outside_volume");
    }
}
