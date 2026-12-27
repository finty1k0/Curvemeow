package io.finty.curvemeow.forge;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.Assembly;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.*;

/**
 * Inclusive, canonical corners. Large boxes enumerate only the sections requested by an operation.
 */
public record Selection(BlockPos min, BlockPos max, SectionIndex sections) {
    public Selection(BlockPos min, BlockPos max) {
        this(min, max, new SectionIndex(min, max));
    }

    public Selection(SectionIndex index) {
        this(index.min(), index.max(), index);
    }

    public static Selection path(PathSelection path) {
        return new Selection(new SectionIndex(path));
    }

    public PathSelection path() {
        return sections.path();
    }

    public Selection {
        min = min.immutable();
        max = max.immutable();
        V extent = Coordinates.v(max).minus(Coordinates.v(min)).plus(V.ONE);
        if (extent.x() < 1
                || extent.y() < 1
                || extent.z() < 1
                || min.equals(max)
                || !min.equals(sections.min())
                || !max.equals(sections.max())) throw new Problem("edit.volume_size");
    }

    public static Selection between(BlockPos a, BlockPos b) {
        V x = Coordinates.v(a), y = Coordinates.v(b);
        return new Selection(WorldQueries.pos(x.min(y)), WorldQueries.pos(x.max(y)));
    }

    public V size() {
        return Coordinates.v(max).minus(Coordinates.v(min)).plus(V.ONE);
    }

    public boolean contains(BlockPos p) {
        if (path() != null) {
            long i = sections.ordinal(p.getX(), p.getY(), p.getZ());
            return i >= 0 && sections.part(i).contains(p.getX(), p.getY(), p.getZ());
        }
        return p.getX() >= min.getX()
                && p.getX() <= max.getX()
                && p.getY() >= min.getY()
                && p.getY() <= max.getY()
                && p.getZ() >= min.getZ()
                && p.getZ() <= max.getZ();
    }

    public boolean small() {
        return path() == null && sections().volume() <= 128 && size().len() <= 20;
    }

    public List<BlockPos> positions() {
        // A compatibility view for callers that need ordered individual coordinates.
        // Use sections() for domains larger than Java List can address.
        if (path() != null) return sections.sparse.positions();
        int count = Math.toIntExact(sections().volume());
        int width = max.getX() - min.getX() + 1, height = max.getY() - min.getY() + 1;
        return new AbstractList<>() {
            public int size() {
                return count;
            }

            public BlockPos get(int i) {
                Objects.checkIndex(i, count);
                return min.offset(i % width, i / width % height, i / width / height);
            }
        };
    }

    public List<CellVersion> versions(Level level) {
        return positions().stream().map(p -> CellVersion.at(level, p)).toList();
    }

    public Body read(Level level) {
        if (!small()) {
            var scan = new SelectionScan(this);
            scan.advance(level, Long.MAX_VALUE);
            return scan.body();
        }
        Map<V, Mesh> cells = new TreeMap<>();
        for (BlockPos p : positions()) {
            if (!level.hasChunkAt(p)
                    || Cells.of(level).epoch(net.minecraft.world.level.ChunkPos.asLong(p)) == 0)
                throw new Problem("edit.missing");
            var state = level.getBlockState(p);
            if (state.is(Blocks.AIR)) continue;
            if (!Materials.allowed(state.getBlock()))
                throw new Problem("edit.material", p.toShortString());
            cells.put(
                    Coordinates.v(p.subtract(min)), WorldQueries.current(level, p).shape().mesh());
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
