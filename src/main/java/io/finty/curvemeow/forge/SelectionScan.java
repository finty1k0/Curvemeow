package io.finty.curvemeow.forge;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.Assembly;
import io.finty.curvemeow.templates.Design;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Read on the owning game thread. The finished geometry input has no live chunk references. */
public final class SelectionScan {
    public final Selection box;
    private final SectionIndex index;
    private final boolean remote;
    private final List<SectionIndex.Version> versions = new ArrayList<>();
    private final List<SectionIndex.Part> full = new ArrayList<>();
    private final Map<V, Mesh> occupied = new TreeMap<>();
    private long hash = 0xcbf29ce484222325L;
    private BlockState material;

    public SelectionScan(Selection box) {
        this(box, false);
    }

    public SelectionScan(Selection box, boolean remote) {
        this.remote = remote;
        this.box = box;
        index = box.sections();
        if (box.path() != null) {
            var p = box.path().profile();
            mix(p.shape().ordinal());
            mix(p.left());
            mix(p.right());
            mix(p.above());
            mix(p.below());
            mix(Double.doubleToLongBits(p.radius()));
            for (var pos : box.path().points()) mix(pos.asLong());
        }
    }

    public String stamp() {
        return (remote ? "r" : "") + Long.toUnsignedString(hash, 16);
    }

    public BlockState material() {
        return material;
    }

    private void mix(long x) {
        hash = (hash ^ x) * 0x100000001b3L;
    }

    public boolean current(Level level) {
        // On the server a live Cells.Watch spans releases and the second scan verifies the stamp.
        for (int i = 0; i < versions.size(); i++) {
            var now = (remote ? index.columnPart(i) : index.part(i)).version(level);
            var then = versions.get(i);
            if (remote && now.epoch() != then.epoch()) continue;
            if (!now.equals(then)) return false;
        }
        return true;
    }

    public int count() {
        return versions.size();
    }

    public boolean advance(Level level, long deadline) {
        return advance(level, deadline, part -> true);
    }

    public boolean advance(
            Level level, long deadline, java.util.function.Predicate<SectionIndex.Part> available) {
        return advance(level, deadline, available, null);
    }

    /** Stream previews without retaining a second copy of the entire selection on the server. */
    public interface Output {
        void section(int ordinal, BitSet cubes, Map<Integer, Design> designs);
    }

    public boolean advance(
            Level level,
            long deadline,
            java.util.function.Predicate<SectionIndex.Part> available,
            Output output) {
        var cells = Cells.of(level);
        while (count() < index.count()) {
            var part = remote ? index.columnPart(count()) : index.part(count());
            if (!available.test(part)) return false;
            var lo = part.min();
            var version = part.version(level);
            var chunk = level.getChunkSource().getChunkNow(lo.getX() >> 4, lo.getZ() >> 4);
            if (chunk == null || level.isOutsideBuildHeight(lo) || version.epoch() == 0)
                throw new Problem("edit.missing");
            var section = chunk.getSection(level.getSectionIndex(lo.getY()));
            mix(part.key());
            if (!remote) mix(version.epoch());
            var mask = output == null ? null : new BitSet();
            var designs = output == null ? null : new LinkedHashMap<Integer, Design>();
            if (!section.hasOnlyAir()) {
                var local = new HashMap<V, Mesh>();
                boolean cubes = true;
                for (int i = 0; i < part.size(); i++) {
                    BlockPos p = part.at(i);
                    if (!part.contains(p.getX(), p.getY(), p.getZ())) continue;
                    var state = section.getBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15);
                    if (state.isAir()) continue;
                    if (!Materials.allowed(state.getBlock()))
                        throw new Problem("edit.material", p.toShortString());
                    if (cells.group(p) != null) throw new Problem("edit.volume_group");
                    if (material == null) material = state;
                    mix(i);
                    mix(Block.getId(state));
                    var cell = cells.at(p);
                    if (!remote) mix(cells.revision(p));
                    else if (cell != null) {
                        mix(cell.revision());
                        mix(cell.design().hashCode());
                        mix(Objects.hashCode(cell.surface()));
                    }
                    if (output != null) {
                        if (cell == null) mask.set(i);
                        else designs.put(i, cell.design());
                        continue;
                    }
                    var mesh = WorldQueries.current(level, p).shape().mesh();
                    if (mesh != Mesh.CUBE) cubes = false;
                    local.put(Coordinates.v(p.subtract(box.min())), mesh);
                }
                if (cubes && local.size() == part.size()) full.add(part);
                else occupied.putAll(local);
            }
            if (output != null) output.section(count(), mask, designs);
            versions.add(version);
            if (System.nanoTime() >= deadline) break;
        }
        return count() == index.count();
    }

    public Map<V, Mesh> meshes() {
        var cells = new TreeMap<>(occupied);
        for (var part : full)
            for (int j = 0; j < part.size(); j++)
                cells.put(Coordinates.v(part.at(j).subtract(box.min())), Mesh.CUBE);
        return cells;
    }

    public Body body() {
        if (box.path() == null && full.size() == index.count()) return Body.box(V.ZERO, box.size());
        return Assembly.join(box.size(), meshes());
    }
}
