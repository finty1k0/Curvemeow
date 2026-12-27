package io.finty.curvemeow.server;

import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.server.BatchEdits.Snapshot;

import net.minecraft.core.BlockPos;

import java.io.*;
import java.lang.ref.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.*;

/** Immutable histories can shed their decoded maps after the compressed copy is durable. */
final class HistoryCache {
    private static final Cleaner cleaner = Cleaner.create();
    private volatile Map<BlockPos, Snapshot> pinned;
    private volatile SoftReference<Map<BlockPos, Snapshot>> cache;
    private Path path;

    HistoryCache(Map<BlockPos, Snapshot> entries) {
        pinned = Map.copyOf(entries);
        if (pinned.size() > 4096) CompletableFuture.runAsync(this::spill);
    }

    private void spill() {
        try {
            var file = Files.createTempFile("curvemeow-history-", ".gz");
            path = file;
            cleaner.register(
                    this,
                    () -> {
                        try {
                            Files.deleteIfExists(file);
                        } catch (IOException ignored) {
                        }
                    });
            try (var out =
                    new DataOutputStream(
                            new GZIPOutputStream(
                                    new BufferedOutputStream(Files.newOutputStream(file))))) {
                out.writeInt(pinned.size());
                for (var entry : pinned.entrySet()) {
                    var stamp = entry.getValue().stamp();
                    out.writeLong(entry.getKey().asLong());
                    out.writeLong(stamp.epoch());
                    out.writeLong(stamp.revision());
                    out.writeUTF(stamp.block());
                    EditJournal.write(out, entry.getKey(), entry.getValue().state());
                }
            }
            cache = new SoftReference<>(pinned);
            pinned = null;
        } catch (IOException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Keeping edit history in memory", e);
        }
    }

    synchronized Map<BlockPos, Snapshot> get() {
        var saved = pinned;
        if (saved != null) return saved;
        saved = cache.get();
        if (saved != null) return saved;
        var data = new HashMap<BlockPos, Snapshot>();
        try (var in =
                new DataInputStream(
                        new GZIPInputStream(new BufferedInputStream(Files.newInputStream(path))))) {
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                var p = BlockPos.of(in.readLong());
                var stamp = new CellVersion(p, in.readLong(), in.readLong(), in.readUTF());
                data.put(p, new Snapshot(EditJournal.read(in, p), stamp));
            }
            if (in.read() != -1) throw new IOException("Invalid history");
            saved = Map.copyOf(data);
            cache = new SoftReference<>(saved);
            return saved;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
