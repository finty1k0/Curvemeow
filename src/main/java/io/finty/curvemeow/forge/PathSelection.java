package io.finty.curvemeow.forge;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.V;

import net.minecraft.core.BlockPos;

import java.util.*;

/** Immutable polyline through world block centers. Lengths are in block units. */
public final class PathSelection {
    public enum Shape {
        COLUMN,
        TUBE
    }

    /** Column widths count extra blocks to either side of the centerline. */
    public record Profile(Shape shape, int left, int right, int above, int below, double radius) {
        public Profile {
            Objects.requireNonNull(shape);
            if (left < 0
                    || right < 0
                    || above < 0
                    || below < 0
                    || !Double.isFinite(radius)
                    || radius < 0
                    || (shape == Shape.TUBE ? (left | right | above | below) != 0 : radius != 0))
                throw new Problem("path.invalid");
        }

        public static Profile column(int left, int right, int above, int below) {
            return new Profile(Shape.COLUMN, left, right, above, below, 0);
        }

        public static Profile tube(double radius) {
            return new Profile(Shape.TUBE, 0, 0, 0, 0, radius);
        }

        public int width() {
            return shape == Shape.TUBE ? (int) Math.ceil(radius) : Math.max(left, right);
        }

        public int up() {
            return shape == Shape.TUBE ? width() : above;
        }

        public int down() {
            return shape == Shape.TUBE ? width() : below;
        }
    }

    public static final class Segment {
        private final BlockPos from, to;
        private final int dx, dy, dz, steps;
        private final double length, start, planarSq;
        private final Profile profile;

        private Segment(BlockPos a, BlockPos b, double start, Profile profile) {
            this.from = a;
            this.to = b;
            this.profile = profile;
            this.start = start;
            dx = b.getX() - a.getX();
            dy = b.getY() - a.getY();
            dz = b.getZ() - a.getZ();
            steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
            if (steps == 0) throw new Problem("path.duplicate");
            planarSq = (double) dx * dx + (double) dz * dz;
            length = Math.sqrt(planarSq + (double) dy * dy);
        }

        public BlockPos from() {
            return from;
        }

        public BlockPos to() {
            return to;
        }

        public double length() {
            return length;
        }

        public double start() {
            return start;
        }

        public V direction() {
            return new V(dx, dy, dz).mul(1 / length);
        }

        public int steps() {
            return steps;
        }

        public V point(double t) {
            return new V(from.getX() + t * dx, from.getY() + t * dy, from.getZ() + t * dz);
        }

        // Rasterize along the dominant axis so even a zero-radius path stays connected.
        private boolean spine(long x, long y, long z) {
            long j =
                    Math.abs(dx) == steps
                            ? x * Integer.signum(dx)
                            : Math.abs(dz) == steps
                                    ? z * Integer.signum(dz)
                                    : y * Integer.signum(dy);
            if (j < 0 || j > steps) return false;
            return x == Math.floorDiv(j * dx + steps / 2, steps)
                    && y == Math.floorDiv(j * dy + steps / 2, steps)
                    && z == Math.floorDiv(j * dz + steps / 2, steps);
        }

        public boolean contains(int wx, int wy, int wz) {
            int x = wx - from.getX(), y = wy - from.getY(), z = wz - from.getZ();
            if (spine(x, y, z)) return true;
            double dot = (double) x * dx + (double) z * dz;
            if (profile.shape == Shape.TUBE) {
                double t = clamp((dot + (double) y * dy) / (planarSq + (double) dy * dy));
                double u = x - t * dx, v = y - t * dy, w = z - t * dz;
                return u * u + v * v + w * w <= profile.radius * profile.radius + 1e-10;
            }
            // Travel along +Z has +X on the left. Use this heading for vertical segments.
            double side = planarSq == 0 ? x : (double) x * dz - (double) z * dx;
            double width =
                    side > 0
                            ? profile.left
                            : side < 0 ? profile.right : Math.max(profile.left, profile.right);
            double t = planarSq == 0 ? 0 : clamp(dot / planarSq);
            double u = x - dx * t, w = z - dz * t;
            if (u * u + w * w > width * width + 1e-10) return false;
            if (planarSq == 0)
                return y >= Math.min(0, dy) - profile.below && y <= Math.max(0, dy) + profile.above;
            // Include all heights projecting onto the column on very steep grades.
            double h =
                    Math.abs(dy) > Math.max(Math.abs(dx), Math.abs(dz))
                            ? .5 / Math.max(Math.abs(dx), Math.abs(dz))
                            : 0;
            long a = Math.round(clamp(t - h) * dy), b = Math.round(clamp(t + h) * dy);
            return y >= Math.min(a, b) - profile.below && y <= Math.max(a, b) + profile.above;
        }

        private static double clamp(double t) {
            return Math.max(0, Math.min(1, t));
        }
    }

    private final List<BlockPos> points;
    private final List<Segment> segments;
    private final Profile profile;
    private final double length;

    public PathSelection(List<BlockPos> vertices, Profile profile) {
        if (vertices.size() < 2) throw new Problem("path.short");
        this.profile = Objects.requireNonNull(profile);
        points = vertices.stream().map(BlockPos::immutable).toList();
        var parts = new ArrayList<Segment>();
        double start = 0;
        BlockPos last = null;
        for (var p : points) {
            if ((long) p.getX() - profile.width() < -30000000
                    || (long) p.getX() + profile.width() >= 30000000
                    || (long) p.getZ() - profile.width() < -30000000
                    || (long) p.getZ() + profile.width() >= 30000000
                    || (long) p.getY() - profile.down() < -2048
                    || (long) p.getY() + profile.up() > 2047) throw new Problem("edit.bounds");
            if (last != null) {
                var segment = new Segment(last, p, start, profile);
                parts.add(segment);
                start += segment.length;
            }
            last = p;
        }
        length = start;
        segments = List.copyOf(parts);
    }

    public List<BlockPos> points() {
        return points;
    }

    public List<Segment> segments() {
        return segments;
    }

    public Profile profile() {
        return profile;
    }

    public double length() {
        return length;
    }

    public boolean contains(BlockPos p) {
        for (var segment : segments)
            if (segment.contains(p.getX(), p.getY(), p.getZ())) return true;
        return false;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof PathSelection path
                        && points.equals(path.points)
                        && profile.equals(path.profile);
    }

    @Override
    public int hashCode() {
        return Objects.hash(points, profile);
    }
}
