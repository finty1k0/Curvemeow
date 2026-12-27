package io.finty.curvemeow.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.*;

/** Lazy Y/Z/X directory. Both corners are inclusive, including partial edge sections. */
public record SectionIndex(BlockPos min, BlockPos max) implements Iterable<SectionIndex.Part> {
    public SectionIndex {
        min = min.immutable();
        max = max.immutable();
        if (min.getX() > max.getX() || min.getY() > max.getY() || min.getZ() > max.getZ())
            throw new IllegalArgumentException("Reversed bounds");
    }

    public long volume() {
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
        return (long) dx() * dz() * (1 + (max.getY() >> 4) - (min.getY() >> 4));
    }

    public long ordinal(int x, int y, int z) {
        return (((long) (y >> 4) - (min.getY() >> 4)) * dz() + ((z >> 4) - (min.getZ() >> 4)))
                        * dx()
                + ((x >> 4) - (min.getX() >> 4));
    }

    /**
     * Walk all heights of one column before releasing its ticket. Directory ordinals stay Y/Z/X.
     */
    public Part columnPart(long i) {
        int height = 1 + (max.getY() >> 4) - (min.getY() >> 4);
        return part(i / height + i % height * dx() * dz());
    }

    public Part part(long i) {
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

    public record Part(BlockPos min, BlockPos max) {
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
