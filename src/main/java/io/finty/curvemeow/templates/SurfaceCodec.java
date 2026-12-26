package io.finty.curvemeow.templates;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.Mpd.Entry;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.CRC32C;

/**
 * Optional LDraw comments, one self-contained shard per surface and region. Legacy readers ignore
 * the comments. There is no separate global file or refcount to recover after a crash.
 */
final class SurfaceCodec {
    private static final String PREFIX = "0 CM_SURFACE_1 ";
    private static final int MAX_LINE = 16384;
    private static final int MASK = 0, INCLUDED = 1, EXCLUDED = 2;

    static String append(String text, Map<V, Entry> records) {
        var groups = new TreeMap<UUID, List<Surface.Binding>>();
        for (var e : records.entrySet()) {
            var record = e.getValue();
            var link = record.surface();
            if (link != null && link.matches(e.getKey(), record.design()))
                groups.computeIfAbsent(link.source().id(), k -> new ArrayList<>()).add(link);
        }
        if (groups.isEmpty()) return text;
        int left = Mpd.REGION_LIMIT - text.getBytes(StandardCharsets.UTF_8).length;
        var result = new StringBuilder(text);
        for (var group : groups.values()) {
            var surface = group.get(0).source();
            if (group.size() > 256 || group.stream().anyMatch(b -> !surface.equals(b.source())))
                continue;
            String line = PREFIX + encode(surface, group) + "\r\n";
            // Keep the region writable even at the legacy size limit.
            if (line.length() > left) continue;
            result.append(line);
            left -= line.length();
        }
        return result.toString();
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static String encode(Surface surface, List<Surface.Binding> group) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            uuid(out, surface.id());
            for (int i = 0; i < 3; i++) out.writeInt((int) surface.origin().get(i));
            out.writeUTF(surface.kind().name());
            out.writeByte(surface.face().minDiv());
            out.writeByte(surface.face().nodes().size());
            for (var node : surface.face().nodes()) {
                out.writeBoolean(node != null);
                if (node != null)
                    for (int i = 0; i < 3; i++) out.writeInt((int) Math.round(node.get(i) * V.S));
            }
            V lo = group.get(0).position(), hi = lo;
            for (var b : group) {
                lo = lo.min(b.position());
                hi = hi.max(b.position());
            }
            int dx = (int) (hi.x() - lo.x()) + 1,
                    dy = (int) (hi.y() - lo.y()) + 1,
                    dz = (int) (hi.z() - lo.z()) + 1;
            for (int i = 0; i < 3; i++) out.writeByte((int) (lo.get(i) - surface.origin().get(i)));
            out.writeByte(dx);
            out.writeByte(dy);
            out.writeByte(dz);
            var coverage = new TreeMap<Integer, UUID>();
            for (var b : group) {
                var d = b.position().minus(lo);
                coverage.put((int) (d.x() + dx * (d.y() + dy * d.z())), b.signature());
            }
            int size = dx * dy * dz, n = coverage.size();
            int mode =
                    (size + 7) / 8 <= Math.min(n, size - n) * 3
                            ? MASK
                            : n < size - n ? INCLUDED : EXCLUDED;
            out.writeByte(mode);
            out.writeShort(n);
            if (mode == MASK) {
                var bits = new BitSet(size);
                coverage.keySet().forEach(bits::set);
                out.write(Arrays.copyOf(bits.toByteArray(), (size + 7) / 8));
            } else if (mode == INCLUDED) {
                for (int i : coverage.keySet()) index(out, i);
            } else for (int i = 0; i < size; i++) if (!coverage.containsKey(i)) index(out, i);
            for (var hash : coverage.values()) uuid(out, hash);
            var checksum = new CRC32C();
            checksum.update(bytes.toByteArray());
            out.writeInt((int) checksum.getValue());
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
    }

    private static void index(DataOutputStream out, int i) throws IOException {
        out.writeByte(i >> 16);
        out.writeShort(i);
    }

    static void read(String text, Map<V, Entry> records) {
        if (!text.contains(PREFIX)) return;
        var seen = new HashSet<UUID>();
        var contested = new HashSet<V>();
        var duplicates = new HashSet<UUID>();
        var links = new HashMap<V, Surface.Binding>();
        text.lines()
                .filter(line -> line.startsWith(PREFIX) && line.length() <= MAX_LINE)
                .forEach(
                        line -> {
                            try {
                                var shard = decode(line.substring(PREFIX.length()), records);
                                if (shard.isEmpty()) return;
                                UUID id = shard.values().iterator().next().source().id();
                                if (!seen.add(id)) duplicates.add(id);
                                shard.forEach(
                                        (p, b) -> {
                                            var previous = links.putIfAbsent(p, b);
                                            if (previous != null) contested.add(p);
                                        });
                            } catch (IOException | IllegalArgumentException invalid) {
                                // An invalid optional record must never force recovery of an older
                                // world file.
                            }
                        });
        links.forEach(
                (p, link) -> {
                    if (!contested.contains(p) && !duplicates.contains(link.source().id())) {
                        Entry e = records.get(p);
                        records.put(
                                p, new Entry(e.block(), e.revision(), e.design(), e.group(), link));
                    }
                });
    }

    private static Map<V, Surface.Binding> decode(String code, Map<V, Entry> records)
            throws IOException {
        byte[] bytes = Base64.getDecoder().decode(code);
        if (bytes.length < 48) throw new IOException();
        var crc = new CRC32C();
        crc.update(bytes, 0, bytes.length - 4);
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        UUID id = uuid(in);
        V origin = new V(in.readInt(), in.readInt(), in.readInt());
        var kind = Surface.Kind.valueOf(in.readUTF());
        int div = in.readUnsignedByte(), count = in.readUnsignedByte();
        if (count != 3 && count != 4 && count != 6 && count != 9) throw new IOException();
        var nodes = new ArrayList<V>();
        for (int i = 0; i < count; i++)
            nodes.add(
                    !in.readBoolean()
                            ? null
                            : new V(in.readInt(), in.readInt(), in.readInt()).mul(1.0 / V.S));
        var surface = new Surface(id, origin, new Face(nodes, div), kind);
        V lo = origin.plus(new V(in.readByte(), in.readByte(), in.readByte()));
        int dx = in.readUnsignedByte(), dy = in.readUnsignedByte(), dz = in.readUnsignedByte();
        int size = dx * dy * dz, mode = in.readUnsignedByte(), n = in.readUnsignedShort();
        if (dx > 129 || dy > 129 || dz > 129 || n < 1 || n > 256 || n > size)
            throw new IOException();
        BitSet bits;
        if (mode == MASK) {
            if ((size + 7) / 8 > in.available()) throw new IOException();
            bits = BitSet.valueOf(in.readNBytes((size + 7) / 8));
        } else {
            if (mode != INCLUDED && mode != EXCLUDED) throw new IOException();
            int entries = mode == INCLUDED ? n : size - n;
            if (entries > 256) throw new IOException();
            bits = new BitSet(size);
            for (int i = 0; i < entries; i++) {
                int index = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
                if (index >= size || bits.get(index)) throw new IOException();
                bits.set(index);
            }
            if (mode == EXCLUDED) bits.flip(0, size);
        }
        if (bits.length() > size || bits.cardinality() != n || in.available() != 16 * n + 4)
            throw new IOException();
        var result = new HashMap<V, Surface.Binding>();
        for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1)) {
            V p = lo.plus(new V(i % dx, i / dx % dy, i / dx / dy));
            var binding = new Surface.Binding(surface, p, uuid(in));
            Entry member = records.get(p);
            if (member != null && binding.matches(p, member.design())) result.put(p, binding);
        }
        if ((int) crc.getValue() != in.readInt()) throw new IOException();
        return result;
    }
}
