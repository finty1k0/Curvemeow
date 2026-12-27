package io.finty.curvemeow.storage;

import java.io.*;
import java.util.*;

/** Immutable local codes for a clipped section. Caller owns the global palette. */
public final class SectionPalette {
    private final int[] palette;
    private final short[] sparse;
    private final long[] words;
    private final int bits, mask;

    private SectionPalette(int[] palette, short[] sparse, long[] words) {
        this.palette = palette;
        this.sparse = sparse;
        this.words = words;
        bits = 32 - Integer.numberOfLeadingZeros(palette.length - 1);
        mask = (1 << bits) - 1;
    }

    public int entries() {
        return palette.length;
    }

    public int code(int i) {
        return palette[i];
    }

    public int bytes() {
        return 64 + palette.length * 4 + sparse.length * 2 + words.length * 8;
    }

    public String encoding() {
        return palette.length == 1 ? "uniform" : words.length == 0 ? "sparse" : "palette";
    }

    public static SectionPalette pack(int[] data, int length) {
        if (length < 1 || length > 4096 || length > data.length)
            throw new IllegalArgumentException();
        var counts = new LinkedHashMap<Integer, Integer>();
        int common = data[0], best = 0;
        for (int i = 0; i < length; i++) {
            int n = counts.merge(data[i], 1, Integer::sum);
            if (n > best) {
                best = n;
                common = data[i];
            }
        }
        int[] ids = new int[counts.size()];
        ids[0] = common;
        int n = 1;
        for (var e : counts.entrySet())
            if (e.getKey() == common) e.setValue(0);
            else {
                ids[n] = e.getKey();
                e.setValue(n++);
            }
        int bits = 32 - Integer.numberOfLeadingZeros(ids.length - 1);
        int size = (length * bits + 63) / 64;
        if ((length - best) * 4 <= size * 8) {
            short[] pairs = new short[2 * (length - best)];
            int j = 0;
            for (int i = 0; i < length; i++)
                if (data[i] != common) {
                    pairs[j++] = (short) i;
                    pairs[j++] = counts.get(data[i]).shortValue();
                }
            return new SectionPalette(ids, pairs, new long[0]);
        }
        long[] words = new long[size];
        for (int i = 0; i < length; i++) {
            int bit = i * bits, word = bit >>> 6, shift = bit & 63;
            long v = counts.get(data[i]);
            words[word] |= v << shift;
            if (shift + bits > 64) words[word + 1] |= v >>> (64 - shift);
        }
        return new SectionPalette(ids, new short[0], words);
    }

    public int get(int i) {
        if (words.length == 0) {
            int lo = 0, hi = sparse.length / 2 - 1;
            while (lo <= hi) {
                int k = (lo + hi) >>> 1, j = sparse[k * 2];
                if (j == i) return palette[sparse[k * 2 + 1]];
                if (j < i) lo = k + 1;
                else hi = k - 1;
            }
            return palette[0];
        }
        int bit = i * bits, word = bit >>> 6, shift = bit & 63;
        long v = words[word] >>> shift;
        if (shift + bits > 64) v |= words[word + 1] << (64 - shift);
        return palette[(int) v & mask];
    }

    public void write(DataOutput out) throws IOException {
        out.writeShort(palette.length);
        for (int id : palette) out.writeInt(id);
        out.writeShort(sparse.length);
        for (short n : sparse) out.writeShort(n);
        out.writeShort(words.length);
        for (long n : words) out.writeLong(n);
    }

    public static SectionPalette read(DataInput in) throws IOException {
        int[] ids = new int[in.readUnsignedShort()];
        for (int i = 0; i < ids.length; i++) ids[i] = in.readInt();
        short[] pairs = new short[in.readUnsignedShort()];
        for (int i = 0; i < pairs.length; i++) pairs[i] = in.readShort();
        long[] words = new long[in.readUnsignedShort()];
        for (int i = 0; i < words.length; i++) words[i] = in.readLong();
        return new SectionPalette(ids, pairs, words);
    }
}
