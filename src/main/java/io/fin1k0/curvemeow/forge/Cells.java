package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.collision.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class Cells {
    public interface RegionView {
        Level curvemeow$level();
    }

    public record Cell(Block block, Mesh mesh, long revision, Hull hull) {
        public Cell(Block block, Mesh mesh, long revision) {
            this(block, mesh, revision, Cells.hull(mesh));
        }
    }

    private static final Map<Level, Cells> LEVELS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Mesh, Hull> CACHE =
            new LinkedHashMap<>(256, .75f, true) {
                protected boolean removeEldestEntry(Map.Entry<Mesh, Hull> entry) {
                    return size() > 256;
                }
            };

    public static synchronized Hull hull(Mesh mesh) {
        return CACHE.computeIfAbsent(mesh, Hull::new);
    }

    public static boolean allowed(Block b) {
        return b == Blocks.STONE || b == Blocks.OAK_PLANKS;
    }

    private final Map<Long, Map<BlockPos, Cell>> chunks = new ConcurrentHashMap<>();

    public static Cells of(Level l) {
        return LEVELS.computeIfAbsent(l, k -> new Cells());
    }

    public static Cell get(BlockGetter level, BlockPos p) {
        if (level instanceof RegionView region) level = region.curvemeow$level();
        if (!(level instanceof Level l)) return null;
        Cells cells = LEVELS.get(l);
        return cells == null ? null : cells.at(p);
    }

    public static Cell matching(BlockGetter level, BlockPos p, BlockState state) {
        if (!allowed(state.getBlock())) return null;
        Cell c = get(level, p);
        return c != null && c.block == state.getBlock() ? c : null;
    }

    public Cell at(BlockPos pos) {
        Map<BlockPos, Cell> chunk = chunks.get(ChunkPos.asLong(pos));
        return chunk == null ? null : chunk.get(pos);
    }

    public void put(BlockPos pos, Cell c) {
        long key = ChunkPos.asLong(pos);
        if (c == null) {
            var m = chunks.get(key);
            if (m != null) {
                m.remove(pos);
                if (m.isEmpty()) chunks.remove(key);
            }
        } else chunks.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(pos.immutable(), c);
    }

    public List<Motion.Obstacle> near(AABB a) {
        if (chunks.isEmpty()) return List.of();
        List<Motion.Obstacle> found = new ArrayList<>();
        int x0 = (int) Math.floor(a.minX) >> 4, x1 = (int) Math.floor(a.maxX) >> 4;
        int z0 = (int) Math.floor(a.minZ) >> 4, z1 = (int) Math.floor(a.maxZ) >> 4;
        if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > 4096) {
            chunks.values().forEach(m -> collect(m, a, found));
        } else
            for (int x = x0; x <= x1; x++)
                for (int z = z0; z <= z1; z++) {
                    var m = chunks.get(ChunkPos.asLong(x, z));
                    if (m != null) collect(m, a, found);
                }
        found.sort(Comparator.comparing(Motion.Obstacle::origin));
        return found;
    }

    private void collect(Map<BlockPos, Cell> m, AABB a, List<Motion.Obstacle> found) {
        m.forEach(
                (p, c) -> {
                    if (c.hull.box() == null && a.intersects(new AABB(p)))
                        found.add(new Motion.Obstacle(v(p), c.hull));
                });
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
