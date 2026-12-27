package io.finty.curvemeow.client;

import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.render.SectionGeometry;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;

import java.util.*;
import java.util.concurrent.*;

/**
 * Client thread owns input and invalidation. Render workers only see published immutable sections.
 */
public final class ClientGeometry {
    private ClientGeometry() {}

    /**
     * Client-thread notifications. A reset replaces a complete column, even when empty. A ready
     * section belongs to the live world. A consumer may keep its immutable geometry after unload,
     * but must not write it back into Cells.
     */
    public interface Listener {
        void changed(ClientLevel level, long column, Set<Long> sections, boolean reset);

        void ready(ClientLevel level, SectionGeometry geometry);
    }

    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();

    public static AutoCloseable listen(Listener listener) {
        listeners.add(Objects.requireNonNull(listener));
        return () -> listeners.remove(listener);
    }

    static void notifyChanges(ClientLevel level, Map<Long, Set<Long>> changed, Long reset) {
        if (listeners.isEmpty()) return;
        if (reset != null) changed.computeIfAbsent(reset, k -> new HashSet<>());
        changed.forEach(
                (column, keys) -> {
                    var touched = Set.copyOf(keys);
                    for (var listener : listeners)
                        try {
                            listener.changed(level, column, touched, column.equals(reset));
                        } catch (RuntimeException | LinkageError e) {
                            com.mojang.logging.LogUtils.getLogger()
                                    .warn("Column listener failed", e);
                        }
                });
    }

    private static final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    r -> {
                        var t = new Thread(r, "Curvemeow section builder");
                        t.setDaemon(true);
                        return t;
                    });
    private static final Map<Long, SectionGeometry> published = new ConcurrentHashMap<>();
    private static final Map<Long, Map<BlockPos, SectionGeometry.Input>> sections = new HashMap<>();
    private static final Map<Long, Long> revisions = new HashMap<>();
    private static final Set<Long> pending = new LinkedHashSet<>();
    private static final ArrayDeque<Build> building = new ArrayDeque<>();
    private static long version;

    private record Build(long key, long revision, CompletableFuture<SectionGeometry> result) {}

    public static SectionGeometry section(long key) {
        return published.get(key);
    }

    static void clear() {
        for (var task : building) task.result.cancel(false);
        building.clear();
        pending.clear();
        sections.clear();
        published.clear();
        revisions.clear();
    }

    static void unload(ClientLevel level, long column) {
        for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
            long key = SectionPos.asLong(ChunkPos.getX(column), y, ChunkPos.getZ(column));
            published.remove(key);
            sections.remove(key);
            pending.remove(key);
            revisions.remove(key);
        }
    }

    static void changed(Cells cells, Set<BlockPos> dirty) {
        var invalid = new HashSet<Long>();
        for (var p : dirty) {
            long key = SectionGeometry.section(p);
            var cell = cells.at(p);
            if (cell != null) {
                var input = new SectionGeometry.Input(cell.design(), cell.surface());
                sections.computeIfAbsent(key, k -> new HashMap<>()).put(p.immutable(), input);
            } else {
                var map = sections.get(key);
                if (map == null) continue;
                map.remove(p);
                if (map.isEmpty()) sections.remove(key);
            }
            invalid.add(key);
        }
        for (long key : invalid) {
            published.remove(key);
            if (sections.containsKey(key)) {
                revisions.put(key, ++version);
                pending.add(key);
            } else {
                revisions.remove(key);
                pending.remove(key);
            }
        }
    }

    static void tick(ClientLevel level) {
        while (!building.isEmpty() && building.getFirst().result.isDone()) {
            var job = building.removeFirst();
            if (!Objects.equals(revisions.get(job.key), job.revision)) continue;
            try {
                var geometry = job.result.join();
                published.put(job.key, geometry);
                ready(level, geometry);
            } catch (CompletionException ex) {
                com.mojang.logging.LogUtils.getLogger()
                        .warn("Using original cell models for section {}", job.key, ex.getCause());
            }
        }
        for (var it = pending.iterator(); it.hasNext() && building.size() < 2; ) {
            long key = it.next();
            it.remove();
            long stamp = revisions.get(key);
            var snapshot = Map.copyOf(sections.get(key));
            var result =
                    CompletableFuture.supplyAsync(
                            () -> SectionGeometry.build(key, stamp, snapshot), worker);
            building.addLast(new Build(key, stamp, result));
        }
    }

    private static void ready(ClientLevel level, SectionGeometry geometry) {
        for (var listener : listeners)
            try {
                listener.ready(level, geometry);
            } catch (RuntimeException | LinkageError e) {
                com.mojang.logging.LogUtils.getLogger().warn("Section listener failed", e);
            }
        if (geometry.patches().isEmpty()) return;
        var p = SectionPos.of(geometry.key()).origin();
        net.minecraft.client.Minecraft.getInstance()
                .levelRenderer
                .setBlocksDirty(
                        p.getX(), p.getY(), p.getZ(), p.getX() + 15, p.getY() + 15, p.getZ() + 15);
    }
}
