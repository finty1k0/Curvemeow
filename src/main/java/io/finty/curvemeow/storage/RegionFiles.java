package io.finty.curvemeow.storage;

import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

import com.github.luben.zstd.*;

import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.templates.Mpd;
import io.finty.curvemeow.templates.Mpd.*;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32C;

/** One instance per dimension, accessed serially. A committed manifest is a redo log. */
public final class RegionFiles {
    private final Path dir, marker;

    public RegionFiles(Path dir) {
        this.dir = dir;
        marker = dir.resolve(".curvemeow.commit");
    }

    private static void force(Path dest, byte[] bytes) throws IOException {
        try (FileChannel f = FileChannel.open(dest, WRITE, CREATE, TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) f.write(buffer);
            f.force(true);
        }
    }

    private static void replace(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, REPLACE_EXISTING, ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(from, to, REPLACE_EXISTING);
        }
    }

    private static String checksum(byte[] bytes) {
        CRC32C crc = new CRC32C();
        crc.update(bytes);
        return Long.toHexString(crc.getValue());
    }

    public void recover() throws IOException {
        if (!Files.exists(marker)) return;
        List<String> lines = Files.readAllLines(marker);
        if (lines.isEmpty()) throw new IOException("Empty commit journal");
        for (String line : lines) {
            String[] fields = line.split(" ");
            if (fields.length != 2 || !fields[0].matches("r[.]-?[0-9]+[.]-?[0-9]+[.]mpd[.]zst"))
                throw new IOException("Invalid journal");
            Path path = dir.resolve(fields[0]), pending = dir.resolve(fields[0] + ".new");
            boolean ready = Files.exists(pending);
            Path data = ready ? pending : path;
            if (Files.size(data) > Mpd.REGION_LIMIT * 2L
                    || !checksum(Files.readAllBytes(data)).equals(fields[1]))
                throw new IOException("Journal checksum mismatch " + path);
            if (ready) replace(pending, path);
        }
        Files.delete(marker);
    }

    private static final class RegionTooLarge extends IOException {
        RegionTooLarge() {
            super("MPD exceeds region limit");
        }
    }

    private static Map<V, Entry> decode(Region region, Path path) throws IOException {
        try (var in = new ZstdInputStream(Files.newInputStream(path)).setLongMax(26)) {
            byte[] bytes = in.readNBytes(Mpd.REGION_LIMIT + 1);
            if (bytes.length > Mpd.REGION_LIMIT) throw new RegionTooLarge();
            String text =
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return Mpd.readRegion(region, text);
        } catch (IllegalArgumentException ex) {
            throw new IOException(path + ": " + ex.getMessage(), ex);
        }
    }

    Set<Region> existing(String dimension) throws IOException {
        recover();
        Set<Region> found = new HashSet<>();
        if (Files.isDirectory(dir))
            try (var stream = Files.newDirectoryStream(dir, "r.*")) {
                for (Path path : stream) {
                    String name = path.getFileName().toString();
                    if (name.matches("r[.]-?[0-9]+[.]-?[0-9]+[.]mpd[.]zst([.]bak)?")) {
                        var keys = name.split("[.]");
                        found.add(
                                new Region(
                                        dimension,
                                        Integer.parseInt(keys[1]),
                                        Integer.parseInt(keys[2])));
                    }
                }
            }
        return found;
    }

    public Map<V, Entry> load(Region region) throws IOException {
        recover();
        Path path = dir.resolve(region.name()), backup = dir.resolve(region.name() + ".bak");
        if (!Files.exists(path) && !Files.exists(backup)) return Map.of();
        try {
            return decode(region, path);
        } catch (IOException error) {
            // An unsupported schema is not evidence of corruption. Never restore over it.
            for (Throwable cause = error; cause != null; cause = cause.getCause())
                if (cause instanceof io.finty.curvemeow.diagnostic.Problem p
                        && p.key().equals("mpd.version")) throw error;
            if (!Files.exists(backup) || error instanceof RegionTooLarge) throw error;
            var restored = decode(region, backup);
            if (Files.exists(path))
                Files.move(path, dir.resolve(region.name() + ".bad-" + UUID.randomUUID()));
            Path tmp = dir.resolve(region.name() + ".restore");
            force(tmp, Files.readAllBytes(backup));
            replace(tmp, path);
            System.getLogger("Curvemeow")
                    .log(System.Logger.Level.WARNING, "Recovered backup " + path);
            return restored;
        }
    }

    public void save(Map<Region, Map<V, Entry>> batch) throws IOException {
        if (batch.isEmpty()) return;
        Files.createDirectories(dir);
        recover();
        StringBuilder journal = new StringBuilder();
        for (Region region :
                batch.keySet().stream().sorted(Comparator.comparing(Region::name)).toList()) {
            String name = region.name();
            Path path = dir.resolve(name), tmp = dir.resolve(name + ".new");
            String text = Mpd.region(region, batch.get(region));
            byte[] bytes;
            try (var compressor = new ZstdCompressCtx()) {
                bytes =
                        compressor
                                .setLevel(3)
                                .setChecksum(true)
                                .compress(text.getBytes(StandardCharsets.UTF_8));
            }
            force(tmp, bytes);
            var check = decode(region, tmp);
            if (!check.keySet().equals(batch.get(region).keySet()))
                throw new IOException("Invalid snapshot " + name);
            for (var item : check.entrySet()) {
                var expected = batch.get(region).get(item.getKey());
                var actual = item.getValue();
                if (actual.revision() != expected.revision()
                        || !actual.block().equals(expected.block())
                        || !Objects.equals(actual.group(), expected.group())
                        || !actual.design().sameContent(expected.design()))
                    throw new IOException(
                            "Invalid block in snapshot " + name + " at " + item.getKey());
                if (!Objects.equals(actual.surface(), expected.surface()))
                    System.getLogger("Curvemeow")
                            .log(
                                    System.Logger.Level.WARNING,
                                    "Omitted invalid or oversized surface association at "
                                            + item.getKey());
            }
            if (Files.exists(path)) {
                decode(region, path);
                Path previous = dir.resolve(name + ".previous");
                force(previous, Files.readAllBytes(path));
                replace(previous, dir.resolve(name + ".bak"));
            }
            journal.append(name).append(' ').append(checksum(bytes)).append('\n');
        }
        Path staged = dir.resolve(".curvemeow.prepare");
        force(staged, journal.toString().getBytes(StandardCharsets.UTF_8));
        replace(staged, marker);
        recover();
    }
}
