package io.finty.curvemeow.forge;

import io.finty.curvemeow.collision.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Mpd.Group;
import io.finty.curvemeow.templates.Surface;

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

    public record Cell(
            Block block,
            Design design,
            long revision,
            Hull hull,
            float fill,
            Surface.Binding surface) {
        public Cell(Block block, Design design, long revision, Hull hull, float fill) {
            this(block, design, revision, hull, fill, null);
        }

        public Cell(Block block, Mesh mesh, long revision) {
            this(block, new Design(new Form(mesh), List.of()), revision);
        }

        public Cell(Block block, Design design, long revision) {
            this(block, design, revision, null);
        }

        public Cell(Block block, Design design, long revision, Surface.Binding surface) {
            this(
                    block,
                    design,
                    revision,
                    HullCache.hull(design.shape().mesh()),
                    design.shape().mesh().solid()
                            ? (float) Math.min(1, design.shape().mesh().volume())
                            : 0f,
                    surface);
        }

        public Mesh mesh() {
            return design.shape().mesh();
        }
    }

    private static final Map<Level, Cells> LEVELS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Long, Map<BlockPos, Cell>> chunks = new ConcurrentHashMap<>();

    public static Cells of(Level l) {
        return LEVELS.computeIfAbsent(l, k -> new Cells());
    }

    public static Cell get(BlockGetter level, BlockPos p) {
        if (level instanceof net.minecraft.world.level.chunk.LevelChunk chunk)
            level = chunk.getLevel();
        if (!(level instanceof Level)
                && level instanceof BlockAndTintGetter view
                && view.getModelDataManager() instanceof RegionView region)
            level = region.curvemeow$level();
        if (!(level instanceof Level l)) return null;
        Cells cells = LEVELS.get(l);
        return cells == null ? null : cells.at(p);
    }

    public static Cell matching(BlockGetter level, BlockPos p, BlockState state) {
        if (!Materials.candidate(state)) return null;
        Cell c = get(level, p);
        return c != null && c.block == state.getBlock() ? c : null;
    }

    private final Map<Long, Long> sectionRevisions = new ConcurrentHashMap<>();

    public long sectionRevision(long key) {
        return sectionRevisions.getOrDefault(key, 0L);
    }

    private final java.util.concurrent.CopyOnWriteArrayList<Watch> watches =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Tracks changes even if a scanned column leaves memory before planning finishes. */
    public final class Watch implements AutoCloseable {
        private final Selection box;
        private volatile boolean stale;

        private Watch(Selection box) {
            this.box = box;
        }

        public boolean stale() {
            return stale;
        }

        @Override
        public void close() {
            watches.remove(this);
        }
    }

    public Watch watch(Selection box) {
        var watch = new Watch(box);
        watches.add(watch);
        return watch;
    }

    public void changed(BlockPos p) {
        for (var watch : watches) if (watch.box.contains(p)) watch.stale = true;
        sectionRevisions.merge(
                net.minecraft.core.SectionPos.asLong(p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4),
                1L,
                Long::sum);
    }

    private final Map<Long, Long> epochs = new HashMap<>();
    private final Map<BlockPos, Long> removed = new HashMap<>();

    public long epoch(long chunk) {
        return epochs.getOrDefault(chunk, 0L);
    }

    public void epoch(long chunk, long token) {
        epochs.put(chunk, token);
    }

    public long revision(BlockPos p) {
        Cell c = at(p);
        return c == null ? removed.getOrDefault(p, 0L) : c.revision();
    }

    public Map<BlockPos, Cell> chunk(long key) {
        return Map.copyOf(chunks.getOrDefault(key, Map.of()));
    }

    public Set<BlockPos> positions(long key) {
        Set<BlockPos> positions = new HashSet<>(chunk(key).keySet());
        for (BlockPos p : removed.keySet()) if (ChunkPos.asLong(p) == key) positions.add(p);
        return positions;
    }

    // Server metadata only. Plain grouped blocks never acquire a custom model or hull.
    private final Map<BlockPos, Group> groups = new HashMap<>();

    public Group group(BlockPos p) {
        return groups.get(p);
    }

    public void group(BlockPos p, Group g) {
        if (!Objects.equals(group(p), g)) changed(p);
        if (g == null) groups.remove(p);
        else groups.put(p.immutable(), g);
    }

    public void unload(long key) {
        sectionRevisions
                .keySet()
                .removeIf(
                        s ->
                                ChunkPos.asLong(
                                                net.minecraft.core.SectionPos.x(s),
                                                net.minecraft.core.SectionPos.z(s))
                                        == key);
        groups.keySet().removeIf(p -> ChunkPos.asLong(p) == key);
        chunks.remove(key);
        epochs.remove(key);
        removed.keySet().removeIf(p -> ChunkPos.asLong(p) == key);
    }

    public void update(BlockPos p, Cell cell, long rev) {
        changed(p);
        put(p, cell);
        if (cell == null) removed.put(p.immutable(), rev);
        else removed.remove(p);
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
                        found.add(new Motion.Obstacle(Coordinates.v(p), c.hull));
                });
    }

    // 0.5.x binary compatibility for installed add-ons.
    @Deprecated
    public static V v(BlockPos p) {
        return Coordinates.v(p);
    }

    @Deprecated
    public static V v(Vec3 p) {
        return Coordinates.v(p);
    }

    @Deprecated
    public static boolean allowed(Block b) {
        return Materials.allowed(b);
    }
}
