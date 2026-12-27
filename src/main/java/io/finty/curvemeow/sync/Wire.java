package io.finty.curvemeow.sync;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.templates.Surface;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;
import java.util.zip.*;

/** Reliable ordered Forge connection. At most one in-progress message per direction per peer. */
public final class Wire {
    /** Binary compatibility for old clients of BatchEdits.Snapshot.version(). */
    @Deprecated
    public record Target(BlockPos pos, long epoch, long revision, String block) {
        public static Target at(Level level, BlockPos pos) {
            return from(CellVersion.at(level, pos));
        }

        public static Target from(CellVersion v) {
            return new Target(v.pos(), v.epoch(), v.revision(), v.block());
        }
    }

    public record Request(
            UUID id, String dimension, Action action, List<CellVersion> targets, String text) {}

    public record Update(CellVersion target, byte[] data, Surface.Binding binding) {}

    public sealed interface Incoming permits Reply, Geometry {}

    public enum Status {
        PROGRESS,
        OK,
        REJECTED,
        CONFLICT
    }

    public record Reply(
            UUID id,
            String dimension,
            Component message,
            Status status,
            Long snapshot,
            long epoch,
            List<Update> updates)
            implements Incoming {
        public boolean accepted() {
            return status == Status.OK;
        }
    }

    public static final UUID PUSH = new UUID(0, 0);
    private static final int PART = 24000, LIMIT = 16 << 20;
    private static final SimpleChannel BUS =
            NetworkRegistry.newSimpleChannel(
                    ResourceLocation.fromNamespaceAndPath("curvemeow", "edit"),
                    () -> "9",
                    "9"::equals,
                    "9"::equals);
    private static final Map<Object, Assembly> transfers = new WeakHashMap<>();

    private record Up(byte[] data) {}

    private record Down(byte[] data) {}

    private static BiConsumer<ServerPlayer, Request> server;
    private static Consumer<byte[]> client;

    /**
     * A negative cell starts a clipped section with a cube bitmap. Other rows carry binary shapes.
     */
    public record Row(int section, int cell, byte[] data) {}

    public record Geometry(UUID id, String dimension, List<Row> rows, String stamp)
            implements Incoming {}

    public static void send(ServerPlayer player, Geometry page) {
        encode(player, null, null, page);
    }

    public static void onReply(Consumer<byte[]> handler) {
        client = Objects.requireNonNull(handler);
    }

    public static void init(BiConsumer<ServerPlayer, Request> handler) {
        server = Objects.requireNonNull(handler);
        BUS.registerMessage(
                0,
                Up.class,
                (p, b) -> b.writeByteArray(p.data),
                b -> new Up(b.readByteArray(PART + 16)),
                (p, s) -> {
                    var ctx = s.get();
                    var player = ctx.getSender();
                    ctx.enqueueWork(
                            () -> {
                                if (player != null) receive(player, p.data);
                            });
                    ctx.setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        BUS.registerMessage(
                1,
                Down.class,
                (p, b) -> b.writeByteArray(p.data),
                b -> new Down(b.readByteArray(PART + 16)),
                (p, s) -> {
                    var ctx = s.get();
                    ctx.enqueueWork(() -> receive(null, p.data));
                    ctx.setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void send(Request r) {
        encode(null, r, null);
    }

    public static void send(ServerPlayer p, Reply reply) {
        if (reply.updates.size() <= 1) {
            encode(p, null, reply);
            return;
        }
        int start = 0, bytes = 0;
        for (int i = 0; i < reply.updates.size(); i++) {
            int size = reply.updates.get(i).data().length + 1024;
            if (i > start && (bytes + size > 8 << 20 || i - start == 256)) {
                page(p, reply, start, i);
                start = i;
                bytes = 0;
            }
            bytes += size;
        }
        page(p, reply, start, reply.updates.size());
    }

    private static void page(ServerPlayer p, Reply reply, int start, int end) {
        encode(
                p,
                null,
                new Reply(
                        reply.id,
                        reply.dimension,
                        reply.message,
                        reply.status,
                        start == 0 ? reply.snapshot : null,
                        reply.epoch,
                        reply.updates.subList(start, end)));
    }

    private static void string(DataOutputStream out, String s) throws IOException {
        byte[] data = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(data.length);
        out.write(data);
    }

    private static String string(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max || n > in.available()) throw new IOException("Invalid string");
        return new String(in.readNBytes(n), StandardCharsets.UTF_8);
    }

    private static void target(DataOutputStream out, CellVersion t) throws IOException {
        out.writeLong(t.pos().asLong());
        out.writeLong(t.epoch());
        out.writeLong(t.revision());
        string(out, t.block());
    }

    private static CellVersion target(DataInputStream in) throws IOException {
        return new CellVersion(
                BlockPos.of(in.readLong()), in.readLong(), in.readLong(), string(in, 256));
    }

    private static void encode(ServerPlayer p, Request r, Reply reply) {
        encode(p, r, reply, null);
    }

    private static void encode(ServerPlayer p, Request r, Reply reply, Geometry page) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
                UUID id = p == null ? r.id : page != null ? page.id : reply.id;
                out.writeLong(id.getMostSignificantBits());
                out.writeLong(id.getLeastSignificantBits());
                string(
                        out,
                        p == null ? r.dimension : page != null ? page.dimension : reply.dimension);
                if (p != null) out.writeBoolean(page != null);
                if (p == null) {
                    string(out, r.action.id());
                    out.writeInt(r.targets.size());
                    for (var t : r.targets) target(out, t);
                    string(out, r.text);
                } else if (page != null) {
                    string(out, page.stamp);
                    out.writeInt(page.rows.size());
                    for (var row : page.rows) {
                        out.writeInt(row.section);
                        out.writeShort(row.cell);
                        out.writeInt(row.data.length);
                        out.write(row.data);
                    }
                } else {
                    string(out, Component.Serializer.toJson(reply.message));
                    string(out, reply.status.name());
                    out.writeBoolean(reply.snapshot != null);
                    if (reply.snapshot != null) out.writeLong(reply.snapshot);
                    out.writeLong(reply.epoch);
                    var sources = new LinkedHashMap<Surface, Integer>();
                    for (var u : reply.updates)
                        if (u.binding != null)
                            sources.putIfAbsent(u.binding.source(), sources.size());
                    out.writeShort(sources.size());
                    for (var source : sources.keySet()) ModelBinary.writeSurface(out, source);
                    out.writeInt(reply.updates.size());
                    for (var u : reply.updates) {
                        target(out, u.target);
                        out.writeShort(u.binding == null ? -1 : sources.get(u.binding.source()));
                        if (u.binding != null) {
                            out.writeLong(u.binding.signature().getMostSignificantBits());
                            out.writeLong(u.binding.signature().getLeastSignificantBits());
                        }
                        out.writeInt(u.data.length);
                        out.write(u.data);
                    }
                }
            }
            byte[] data = bytes.toByteArray();
            if (data.length > LIMIT) throw new Problem("edit.message");
            int token = UUID.randomUUID().hashCode();
            for (int i = 0; i < data.length; i += PART) {
                var packet = new ByteArrayOutputStream();
                var out = new DataOutputStream(packet);
                out.writeInt(token);
                out.writeInt(i);
                out.writeInt(data.length);
                out.write(data, i, Math.min(PART, data.length - i));
                if (p == null) BUS.sendToServer(new Up(packet.toByteArray()));
                else
                    BUS.send(
                            PacketDistributor.PLAYER.with(() -> p), new Down(packet.toByteArray()));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private record Assembly(int token, int length, ByteArrayOutputStream bytes) {}

    private static void receive(ServerPlayer p, byte[] packet) {
        Object key = p == null ? BUS : p;
        try {
            var part = new DataInputStream(new ByteArrayInputStream(packet));
            int token = part.readInt(), offset = part.readInt(), total = part.readInt();
            if (total <= 0 || total > (p == null ? LIMIT : 3 << 20))
                throw new IOException("Invalid packet length");
            Assembly a;
            synchronized (transfers) {
                if (offset == 0)
                    transfers.put(key, new Assembly(token, total, new ByteArrayOutputStream()));
                a = transfers.get(key);
                if (a == null
                        || a.token != token
                        || a.length != total
                        || a.bytes.size() != offset
                        || offset + part.available() > total)
                    throw new IOException("Invalid fragment");
                part.transferTo(a.bytes);
                if (a.bytes.size() != total) return;
                transfers.remove(key);
            }
            var compressed = a.bytes.toByteArray();
            if (p == null) {
                client.accept(compressed);
                return;
            }
            var in = inflate(compressed, 3 << 20);
            UUID id = new UUID(in.readLong(), in.readLong());
            String dimension = string(in, 256);
            Action action = Action.decode(string(in, 32));
            int count = in.readInt();
            if (count < 0 || count > 128) throw new IOException("Too many cells");
            List<CellVersion> targets = new ArrayList<>();
            for (int i = 0; i < count; i++) targets.add(target(in));
            server.accept(p, new Request(id, dimension, action, targets, string(in, 2 << 20)));
        } catch (Exception ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Curvemeow message rejected", ex);
        }
    }

    private static DataInputStream inflate(byte[] compressed, int limit) throws IOException {
        try (var zip = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            byte[] data = zip.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("Message too large");
            return new DataInputStream(new ByteArrayInputStream(data));
        }
    }

    /** Called by the client decoder. Never touches a live level. */
    public static Incoming decode(byte[] compressed) throws IOException {
        var in = inflate(compressed, 16 << 20);
        UUID id = new UUID(in.readLong(), in.readLong());
        String dimension = string(in, 256);
        if (in.readBoolean()) {
            String stamp = string(in, 32);
            int count = in.readInt();
            if (count < 0 || count > 4096) throw new IOException("Invalid geometry page");
            var rows = new ArrayList<Row>();
            for (int i = 0; i < count; i++) {
                int section = in.readInt(), cell = in.readShort(), length = in.readInt();
                if (section < 0
                        || cell < -1
                        || cell >= 4096
                        || length < 0
                        || length > (cell < 0 ? 512 : ModelBinary.LIMIT)
                        || length > in.available()) throw new IOException("Invalid geometry row");
                rows.add(new Row(section, cell, in.readNBytes(length)));
            }
            return new Geometry(id, dimension, rows, stamp);
        } else {
            Component message =
                    Objects.requireNonNull(Component.Serializer.fromJson(string(in, 8192)));
            Status status = Status.valueOf(string(in, 32));
            Long snapshot = in.readBoolean() ? in.readLong() : null;
            long epoch = in.readLong();
            int n = in.readUnsignedShort();
            if (n > 256) throw new IOException("Too many sources");
            var sources = new ArrayList<Surface>();
            for (int i = 0; i < n; i++) sources.add(ModelBinary.readSurface(in));
            int count = in.readInt();
            if (count < 0 || count > 256) throw new IOException("Too many placements");
            var updates = new ArrayList<Update>();
            for (int i = 0; i < count; i++) {
                var target = target(in);
                int source = in.readShort();
                Surface.Binding binding =
                        source == -1
                                ? null
                                : new Surface.Binding(
                                        sources.get(source),
                                        Coordinates.v(target.pos()),
                                        new UUID(in.readLong(), in.readLong()));
                int length = in.readInt();
                if (length < 0 || length > ModelBinary.LIMIT || length > in.available())
                    throw new IOException("Invalid model length");
                updates.add(new Update(target, in.readNBytes(length), binding));
            }
            return new Reply(id, dimension, message, status, snapshot, epoch, updates);
        }
    }
}
