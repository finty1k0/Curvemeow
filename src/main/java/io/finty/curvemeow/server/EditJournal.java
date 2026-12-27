package io.finty.curvemeow.server;

import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.server.BatchEdits.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.storage.LevelResource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * A write-ahead undo log. Published by rename before any world write. Only restore exact
 * post-images on recovery, never blocks subsequently changed by another editor.
 */
final class EditJournal {
    static Path directory(ServerPlayer player) {
        var level = player.serverLevel();
        var id = level.dimension().location();
        return level.getServer()
                .getWorldPath(LevelResource.ROOT)
                .resolve("meshtiles")
                .resolve(id.getNamespace())
                .resolve(id.getPath())
                .resolve("pending")
                .resolve(player.getUUID().toString());
    }

    record Change(BlockPos pos, State before, State after) {}

    static Path save(Path directory, UUID id, Plan plan, List<Plan> pages) {
        Path part = directory.resolve(id + ".tmp"), target = directory.resolve(id + ".undo");
        try {
            Files.createDirectories(directory);
            try (var stream = new FileOutputStream(part.toFile());
                    var zip = new GZIPOutputStream(new BufferedOutputStream(stream));
                    var out = new DataOutputStream(zip)) {
                out.writeInt(0x434d0600);
                out.writeInt(plan.after().size());
                for (var page : pages)
                    for (var e : page.after().entrySet()) {
                        var pos = e.getKey();
                        out.writeLong(pos.asLong());
                        write(out, pos, plan.before().get(pos).state());
                        write(out, pos, e.getValue());
                    }
                zip.finish();
                zip.flush();
                stream.getFD().sync();
            }
            return Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void write(DataOutputStream out, BlockPos pos, State state) throws IOException {
        NbtIo.write(NbtUtils.writeBlockState(state.block()), out);
        if (state.design().equals(Design.CUBE) && state.group() == null) {
            out.writeInt(0);
            return;
        }
        var region = Mpd.Region.at("journal", pos.getX(), pos.getZ());
        var entry =
                new Mpd.Entry(
                        BuiltInRegistries.BLOCK.getKey(state.block().getBlock()).toString(),
                        1,
                        state.design(),
                        state.group(),
                        state.surface());
        var text = Mpd.region(region, Map.of(Coordinates.v(pos), entry));
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static State read(DataInputStream in, BlockPos p) throws IOException {
        var block = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtIo.read(in));
        int length = in.readInt();
        if (length == 0) return new State(block, Design.CUBE, null);
        if (length < 0 || length > Mpd.REGION_LIMIT) throw new IOException("Bad undo record");
        var region = Mpd.Region.at("journal", p.getX(), p.getZ());
        var data =
                Mpd.readRegion(region, new String(in.readNBytes(length), StandardCharsets.UTF_8))
                        .get(Coordinates.v(p));
        return new State(block, data.design(), data.group(), data.surface());
    }

    static Path cursor(Path file) {
        return file.resolveSibling(file.getFileName() + ".cursor");
    }

    static void mark(Path file, int issued) {
        try (var handle = new RandomAccessFile(cursor(file).toFile(), "rwd")) {
            handle.writeInt(issued);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<Change> load(Path file) {
        var changes = new ArrayList<Change>();
        try (var in =
                new DataInputStream(
                        new GZIPInputStream(new BufferedInputStream(Files.newInputStream(file))))) {
            if (in.readInt() != 0x434d0600) throw new IOException("Bad undo record");
            int count = in.readInt();
            if (count < 1) throw new IOException("Bad undo count");
            for (int i = 0; i < count; i++) {
                var p = BlockPos.of(in.readLong());
                changes.add(new Change(p, read(in, p), read(in, p)));
            }
            if (in.read() != -1) throw new IOException("Trailing undo data");
            if (!Files.exists(cursor(file))) return List.of();
            try (var handle = new RandomAccessFile(cursor(file).toFile(), "r")) {
                int issued = handle.readInt();
                if (issued < 0 || issued > count) throw new IOException("Invalid undo cursor");
                Collections.reverse(changes.subList(0, issued));
                return new ArrayList<>(changes.subList(0, issued));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
