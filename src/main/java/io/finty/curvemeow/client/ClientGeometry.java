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
        if (geometry.patches().isEmpty()) return;
        var p = SectionPos.of(geometry.key()).origin();
        net.minecraft.client.Minecraft.getInstance()
                .levelRenderer
                .setBlocksDirty(
                        p.getX(), p.getY(), p.getZ(), p.getX() + 15, p.getY() + 15, p.getZ() + 15);
    }
}
