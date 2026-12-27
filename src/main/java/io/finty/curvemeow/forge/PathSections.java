package io.finty.curvemeow.forge;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.V;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

/** Walk short intervals along each segment. No traversal or allocation over the outer box. */
final class PathSections {
    final PathSelection path;
    final List<SectionIndex.Part> ordered;
    final List<SectionIndex.Part> byColumn;
    final Map<Long, Integer> ordinals = new HashMap<>();
    final Set<Long> columns = new HashSet<>();
    final long volume;
    final BlockPos min, max;

    PathSections(PathSelection path) {
        this.path = path;
        var masks = new HashMap<Long, BitSet>();
        long tests = 0;
        var profile = path.profile();
        int radius = profile.width();
        var low = new V(radius + 1, profile.down() + 1, radius + 1);
        var high = new V(radius + 1, profile.up() + 1, radius + 1);
        for (var segment : path.segments()) {
            int steps = segment.steps();
            int stride = Math.max(16, radius);
            for (int offset = 0; offset < steps; offset += stride) {
                if (Thread.currentThread().isInterrupted()) throw new Problem("edit.cancelled");
                var a = segment.point((double) offset / steps);
                var b = segment.point((double) Math.min(offset + stride, steps) / steps);
                V lo = a.min(b).minus(low), hi = a.max(b).plus(high);
                int x0 = (int) Math.ceil(lo.x()), x1 = (int) Math.floor(hi.x());
                int z0 = (int) Math.ceil(lo.z()), z1 = (int) Math.floor(hi.z());
                int y0 = Math.max(-2048, (int) Math.ceil(lo.y())),
                        y1 = Math.min(2047, (int) Math.floor(hi.y()));
                // Count candidate tests and resident masks, never empty space between bends.
                tests += (1L + x1 - x0) * (1L + y1 - y0) * (1L + z1 - z0);
                if (tests > 1L << 29) throw new Problem("path.budget");
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++)
                        for (int x = x0; x <= x1; x++) {
                            if ((x & 255) == 0 && Thread.currentThread().isInterrupted())
                                throw new Problem("edit.cancelled");
                            if (!segment.contains(x, y, z)) continue;
                            long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
                            masks.computeIfAbsent(key, k -> new BitSet(4096)).set(bit(x, y, z));
                            if (masks.size() > 65536) throw new Problem("path.budget");
                        }
            }
        }

        var parts = new ArrayList<SectionIndex.Part>(masks.size());
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        long total = 0;
        for (var e : masks.entrySet()) {
            var origin = SectionPos.of(e.getKey()).origin();
            var bits = e.getValue();
            int ax = 15, ay = 15, az = 15, bx = 0, by = 0, bz = 0;
            for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1)) {
                int x = i & 15, y = i >> 8, z = (i >> 4) & 15;
                ax = Math.min(ax, x);
                ay = Math.min(ay, y);
                az = Math.min(az, z);
                bx = Math.max(bx, x);
                by = Math.max(by, y);
                bz = Math.max(bz, z);
            }
            var lo = origin.offset(ax, ay, az);
            var hi = origin.offset(bx, by, bz);
            parts.add(new SectionIndex.Part(lo, hi, bits));
            x0 = Math.min(x0, lo.getX());
            y0 = Math.min(y0, lo.getY());
            z0 = Math.min(z0, lo.getZ());
            x1 = Math.max(x1, hi.getX());
            y1 = Math.max(y1, hi.getY());
            z1 = Math.max(z1, hi.getZ());
            columns.add(ChunkPos.asLong(lo));
            total += bits.cardinality();
        }
        min = new BlockPos(x0, y0, z0);
        max = new BlockPos(x1, y1, z1);
        volume = total;
        Comparator<SectionIndex.Part> x = Comparator.comparingInt(p -> p.min().getX() >> 4),
                z = Comparator.comparingInt(p -> p.min().getZ() >> 4),
                y = Comparator.comparingInt(p -> p.min().getY() >> 4);
        parts.sort(y.thenComparing(z).thenComparing(x));
        ordered = List.copyOf(parts);
        for (int i = 0; i < ordered.size(); i++) ordinals.put(ordered.get(i).key(), i);
        parts.sort(z.thenComparing(x).thenComparing(y));
        byColumn = List.copyOf(parts);
    }

    static int bit(int x, int y, int z) {
        return (x & 15) | ((z & 15) << 4) | ((y & 15) << 8);
    }

    List<BlockPos> positions() {
        int[] ends = new int[ordered.size()];
        int n = 0;
        for (int i = 0; i < ends.length; i++) ends[i] = n += ordered.get(i).selected();
        return new AbstractList<>() {
            public int size() {
                return (int) volume;
            }

            public BlockPos get(int i) {
                Objects.checkIndex(i, size());
                int part = Arrays.binarySearch(ends, i + 1);
                if (part < 0) part = ~part;
                return ordered.get(part).member(i - (part == 0 ? 0 : ends[part - 1]));
            }
        };
    }
}
