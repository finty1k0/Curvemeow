package io.finty.curvemeow.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.*;

/** Lazy Y/Z/X directory. Both corners are inclusive, including partial edge sections. */
public final class SectionIndex implements Iterable<SectionIndex.Part> {
    private final BlockPos min, max;
    final PathSections sparse;

    public SectionIndex(PathSelection path) {
        sparse = new PathSections(path);
        min = sparse.min;
        max = sparse.max;
    }

    public BlockPos min() {
        return min;
    }

    public BlockPos max() {
        return max;
    }

    public PathSelection path() {
        return sparse == null ? null : sparse.path;
    }

    public long columns() {
        return sparse == null ? (long) dx() * dz() : sparse.columns.size();
    }

    public boolean hasColumn(ChunkPos p) {
        return sparse == null
                ? p.x >= (min.getX() >> 4)
                        && p.x <= (max.getX() >> 4)
                        && p.z >= (min.getZ() >> 4)
                        && p.z <= (max.getZ() >> 4)
                : sparse.columns.contains(p.toLong());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SectionIndex other
                && min.equals(other.min)
                && max.equals(other.max)
                && Objects.equals(path(), other.path());
    }

    @Override
    public int hashCode() {
        return Objects.hash(min, max, path());
    }

    public SectionIndex(BlockPos min, BlockPos max) {
        this.min = min.immutable();
        this.max = max.immutable();
        sparse = null;

        if (min.getX() > max.getX() || min.getY() > max.getY() || min.getZ() > max.getZ())
            throw new IllegalArgumentException("Reversed bounds");
    }

    public long volume() {
        if (sparse != null) return sparse.volume;
        return Math.multiplyExact(
                Math.multiplyExact(1L + max.getX() - min.getX(), 1L + max.getZ() - min.getZ()),
                1L + max.getY() - min.getY());
    }

    private int dx() {
        return 1 + (max.getX() >> 4) - (min.getX() >> 4);
    }

    private int dz() {
        return 1 + (max.getZ() >> 4) - (min.getZ() >> 4);
    }

    public long count() {
        if (sparse != null) return sparse.ordered.size();
        return (long) dx() * dz() * (1 + (max.getY() >> 4) - (min.getY() >> 4));
    }

    /** A sparse directory returns -1 for a section outside the selected path. */
    public long ordinal(int x, int y, int z) {
        if (sparse != null)
            return sparse.ordinals.getOrDefault(SectionPos.asLong(x >> 4, y >> 4, z >> 4), -1);
        return (((long) (y >> 4) - (min.getY() >> 4)) * dz() + ((z >> 4) - (min.getZ() >> 4)))
                        * dx()
                + ((x >> 4) - (min.getX() >> 4));
    }

    /**
     * Walk all heights of one column before releasing its ticket. Directory ordinals stay Y/Z/X.
     */
    public Part columnPart(long i) {
        if (sparse != null) return sparse.byColumn.get(Math.toIntExact(i));
        int height = 1 + (max.getY() >> 4) - (min.getY() >> 4);
        return part(i / height + i % height * dx() * dz());
    }

    public Part part(long i) {
        if (sparse != null) return sparse.ordered.get(Math.toIntExact(i));
        if (i < 0 || i >= count()) throw new IndexOutOfBoundsException();
        int x = ((min.getX() >> 4) + (int) (i % dx())) << 4,
                y = ((min.getY() >> 4) + (int) (i / dx() / dz())) << 4,
                z = ((min.getZ() >> 4) + (int) (i / dx() % dz())) << 4;
        return new Part(
                new BlockPos(
                        Math.max(min.getX(), x), Math.max(min.getY(), y), Math.max(min.getZ(), z)),
                new BlockPos(
                        Math.min(max.getX(), x + 15),
                        Math.min(max.getY(), y + 15),
                        Math.min(max.getZ(), z + 15)));
    }

    public Iterator<Part> iterator() {
        return new Iterator<>() {
            long next;

            public boolean hasNext() {
                return next < count();
            }

            public Part next() {
                if (!hasNext()) throw new NoSuchElementException();
                return part(next++);
            }
        };
    }

    public record Version(long epoch, long revision) {}

    public static final class Part {
        private final BlockPos min, max;
        private final BitSet members;

        public Part(BlockPos min, BlockPos max) {
            this(min, max, null);
        }

        Part(BlockPos min, BlockPos max, BitSet members) {
            this.min = min.immutable();
            this.max = max.immutable();
            this.members = members;
        }

        public BlockPos min() {
            return min;
        }

        public BlockPos max() {
            return max;
        }

        public int selected() {
            return members == null ? size() : members.cardinality();
        }

        public boolean contains(int x, int y, int z) {
            return x >= min.getX()
                    && x <= max.getX()
                    && y >= min.getY()
                    && y <= max.getY()
                    && z >= min.getZ()
                    && z <= max.getZ()
                    && (members == null || members.get(PathSections.bit(x, y, z)));
        }

        /** A clipped part's minimum need not itself be inside the path. */
        public BlockPos first() {
            return members == null ? min : member(0);
        }

        BlockPos member(int i) {
            int bit = members.nextSetBit(0);
            while (i-- > 0) bit = members.nextSetBit(bit + 1);
            return new BlockPos(
                    (min.getX() & ~15) + (bit & 15),
                    (min.getY() & ~15) + (bit >> 8),
                    (min.getZ() & ~15) + ((bit >> 4) & 15));
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Part other
                    && min.equals(other.min)
                    && max.equals(other.max)
                    && Objects.equals(members, other.members);
        }

        @Override
        public int hashCode() {
            return Objects.hash(min, max, members);
        }

        public long key() {
            return SectionPos.asLong(min.getX() >> 4, min.getY() >> 4, min.getZ() >> 4);
        }

        public int width() {
            return max.getX() - min.getX() + 1;
        }

        public int depth() {
            return max.getZ() - min.getZ() + 1;
        }

        public int size() {
            return width() * depth() * (max.getY() - min.getY() + 1);
        }

        public int index(int x, int y, int z) {
            return ((y - min.getY()) * depth() + z - min.getZ()) * width() + x - min.getX();
        }

        public BlockPos at(int i) {
            return min.offset(i % width(), i / width() / depth(), i / width() % depth());
        }

        public Version version(Level l) {
            var cells = Cells.of(l);
            return new Version(cells.epoch(ChunkPos.asLong(min)), cells.sectionRevision(key()));
        }
    }
}
