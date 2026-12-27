package io.finty.curvemeow.render;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

import java.util.*;

/**
 * Immutable CPU geometry. A source describes curvature, while each cell owns its exact cut, decals
 * and coverage. Positions in the public maps are absolute integer block coordinates.
 */
public final class SectionGeometry {
    public record Input(Design design, Surface.Binding binding) {
        public Input {
            Objects.requireNonNull(design);
        }
    }

    public static final class Patch {
        private final Surface source;
        private final Set<BlockPos> members;
        private final SurfaceBasis.Window window;
        private final BlockPos origin;

        private Patch(Surface source, Set<BlockPos> members, BlockPos origin) {
            this.source = source;
            this.members = Set.copyOf(members);
            this.origin = origin;
            var relative =
                    new V(origin.getX(), origin.getY(), origin.getZ()).minus(source.origin());
            window = SurfaceBasis.of(source.face()).clip(relative);
        }

        public Surface source() {
            return source;
        }

        public Set<BlockPos> members() {
            return members;
        }

        /** Resolve a normal only on linked geometry. Borders and unmapped cuts can fall back. */
        public V normal(BlockPos at, V vertex, V fallback) {
            if (!members.contains(at)) return fallback;
            V local =
                    vertex.plus(
                            new V(
                                    at.getX() - origin.getX(),
                                    at.getY() - origin.getY(),
                                    at.getZ() - origin.getZ()));
            V result = window.normal(local, fallback);
            return result == null ? fallback : result;
        }
    }

    private final long key, revision;
    private final SectionMesh mesh;
    private final Map<BlockPos, Input> cells;
    private final Map<BlockPos, Patch> owners;
    private final List<Patch> patches;
    private final BitSet coverage = new BitSet(4096);

    public static SectionGeometry build(long key, long revision, Map<BlockPos, Input> snapshot) {
        return new SectionGeometry(key, revision, snapshot);
    }

    private SectionGeometry(long key, long revision, Map<BlockPos, Input> snapshot) {
        this.key = key;
        this.revision = revision;
        var origin = SectionPos.of(key).origin();
        var groups = new LinkedHashMap<Surface, Set<BlockPos>>();
        var definitions = new HashMap<UUID, Surface>();
        var ambiguous = new HashSet<UUID>();
        var members = new HashMap<BlockPos, Input>();
        snapshot.forEach(
                (position, input) -> {
                    var pos = position.immutable();
                    if (section(pos) != key)
                        throw new IllegalArgumentException("Cell outside section");
                    members.put(pos, input);
                    var link = input.binding;
                    if (link == null
                            || !link.matches(
                                    new V(pos.getX(), pos.getY(), pos.getZ()), input.design))
                        return;
                    var src = link.source();
                    var prior = definitions.putIfAbsent(src.id(), src);
                    if (prior != null && !prior.equals(src)) ambiguous.add(src.id());
                    groups.computeIfAbsent(src, s -> new LinkedHashSet<>()).add(pos);
                });
        cells = Map.copyOf(members);
        var byCell = new HashMap<BlockPos, Patch>();
        var views = new ArrayList<Patch>();
        groups.forEach(
                (source, positions) -> {
                    if (ambiguous.contains(source.id())) return;
                    Patch patch;
                    try {
                        patch = new Patch(source, positions, origin);
                    } catch (io.finty.curvemeow.diagnostic.Problem unsupported) {
                        return;
                    }
                    views.add(patch);
                    for (var pos : positions) {
                        byCell.put(pos, patch);
                        coverage.set(index(pos));
                    }
                });
        owners = Map.copyOf(byCell);
        patches = List.copyOf(views);
        mesh = new SectionMesh(this);
    }

    public static long section(BlockPos p) {
        return SectionPos.asLong(p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4);
    }

    public static int index(BlockPos p) {
        return (p.getX() & 15) | ((p.getZ() & 15) << 4) | ((p.getY() & 15) << 8);
    }

    public SectionMesh mesh() {
        return mesh;
    }

    public long key() {
        return key;
    }

    public long revision() {
        return revision;
    }

    public Map<BlockPos, Input> cells() {
        return cells;
    }

    public List<Patch> patches() {
        return patches;
    }

    public Patch owner(BlockPos pos) {
        return owners.get(pos);
    }

    public BitSet coverage() {
        return (BitSet) coverage.clone();
    }
}
