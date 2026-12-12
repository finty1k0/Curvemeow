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
            throw new IllegalStateException("区域只读 " + r.name(), errors.get(r));
        return regions.computeIfAbsent(
                r,
                key -> {
                    try {
                        return new HashMap<>(io.submit(() -> files.load(key)).get());
                    } catch (Exception e) {
                        errors.put(key, e);
                        throw new IllegalStateException("无法读取 " + key.name(), e);
                    }
                });
    }

    public void change(Region region, V p, Entry value) {
        var m = region(region);
        if (value == null) m.remove(p);
        else m.put(p, value);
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
