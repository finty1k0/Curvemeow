package io.fin1k0.curvemeow.storage;

import io.fin1k0.curvemeow.geometry.V;
import io.fin1k0.curvemeow.templates.Mpd.*;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/** Mutations are confined to the level thread. Only immutable snapshots go to the IO worker. */
public final class RegionStore implements AutoCloseable {
    private final RegionFiles files;
    private final ExecutorService io =
            Executors.newSingleThreadExecutor(
                    r -> {
                        Thread t = new Thread(r, "CurveMeow IO");
                        t.setDaemon(true);
                        return t;
                    });
    private final Map<Region, Map<V, Entry>> regions = new HashMap<>();

    private record Chunk(int x, int z) {
        static Chunk at(V p) {
            return new Chunk(Math.floorDiv((int) p.x(), 16), Math.floorDiv((int) p.z(), 16));
        }
    }

    private final Map<Chunk, Map<V, Entry>> byChunk = new HashMap<>();
    private final Map<Region, Throwable> errors = new HashMap<>();
    private final Set<Region> dirty = new HashSet<>();
    private Set<Region> writing = Set.of();
    private CompletableFuture<Void> pending;
    private long first, last, retry;

    public RegionStore(Path path) {
        files = new RegionFiles(path);
    }

    public Map<V, Entry> region(Region r) {
        if (errors.containsKey(r))
            throw new IllegalStateException("Read-only region " + r.name(), errors.get(r));
        return regions.computeIfAbsent(
                r,
                key -> {
                    try {
                        var loaded = new HashMap<>(io.submit(() -> files.load(key)).get());
                        loaded.forEach(
                                (p, v) ->
                                        byChunk.computeIfAbsent(Chunk.at(p), k -> new HashMap<>())
                                                .put(p, v));
                        return loaded;
                    } catch (Exception e) {
                        errors.put(key, e);
                        throw new IllegalStateException("Cannot read region " + key.name(), e);
                    }
                });
    }

    public Map<V, Entry> chunk(Region region, int x, int z) {
        region(region);
        return byChunk.getOrDefault(new Chunk(x, z), Map.of());
    }

    public void change(Region region, V p, Entry value) {
        var m = region(region);
        var index = byChunk.computeIfAbsent(Chunk.at(p), key -> new HashMap<>());
        if (value == null) {
            m.remove(p);
            index.remove(p);
            if (index.isEmpty()) byChunk.remove(Chunk.at(p));
        } else {
            m.put(p, value);
            index.put(p, value);
        }
        if (dirty.isEmpty()) first = System.currentTimeMillis();
        dirty.add(region);
        last = System.currentTimeMillis();
    }

    public void tick() {
        long now = System.currentTimeMillis();
        if (pending != null && pending.isDone()) complete();
        if (pending == null
                && !dirty.isEmpty()
                && now >= retry
                && (now - last >= 2000 || now - first >= 10000)) schedule();
    }

    private void schedule() {
        Map<Region, Map<V, Entry>> copies = new HashMap<>();
        for (Region r : dirty) copies.put(r, Map.copyOf(regions.get(r)));
        writing = copies.keySet();
        dirty.clear();
        pending =
                CompletableFuture.runAsync(
                        () -> {
                            try {
                                files.save(copies);
                            } catch (IOException ex) {
                                throw new UncheckedIOException(ex);
                            }
                        },
                        io);
    }

    private void complete() {
        try {
            pending.join();
        } catch (CompletionException e) {
            dirty.addAll(writing);
            retry = System.currentTimeMillis() + 5000;
            throw e;
        } finally {
            pending = null;
            writing = Set.of();
        }
    }

    public void flush() {
        if (pending != null) complete();
        if (!dirty.isEmpty()) {
            schedule();
            complete();
        }
    }

    public void close() {
        try {
            flush();
        } finally {
            io.shutdown();
        }
    }
}
