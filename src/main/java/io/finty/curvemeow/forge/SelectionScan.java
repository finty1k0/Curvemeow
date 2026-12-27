package io.finty.curvemeow.forge;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.Assembly;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Read on the owning game thread. The finished geometry input has no live chunk references. */
public final class SelectionScan {
    public final Selection box;
    private final SectionIndex index;
    private final List<SectionIndex.Version> versions = new ArrayList<>();
    private final List<SectionIndex.Part> full = new ArrayList<>();
    private final Map<V, Mesh> occupied = new TreeMap<>();
    private long hash = 0xcbf29ce484222325L;
    private BlockState material;

    public SelectionScan(Selection box) {
        this.box = box;
        index = box.sections();
    }

    public String stamp() {
        return Long.toUnsignedString(hash, 16);
    }

    public BlockState material() {
        return material;
    }

    private void mix(long x) {
        hash = (hash ^ x) * 0x100000001b3L;
    }

    public boolean current(Level level) {
        for (int i = 0; i < versions.size(); i++)
            if (!index.part(i).version(level).equals(versions.get(i))) return false;
        return true;
    }

    public int count() {
        return versions.size();
    }

    public boolean advance(Level level, long deadline) {
        var cells = Cells.of(level);
        while (count() < index.count()) {
            var part = index.part(count());
            var lo = part.min();
            var version = part.version(level);
            var chunk = level.getChunkSource().getChunkNow(lo.getX() >> 4, lo.getZ() >> 4);
            if (chunk == null || level.isOutsideBuildHeight(lo) || version.epoch() == 0)
                throw new Problem("edit.missing");
            var section = chunk.getSection(level.getSectionIndex(lo.getY()));
            mix(part.key());
            mix(version.epoch());
            if (!section.hasOnlyAir()) {
                var local = new HashMap<V, Mesh>();
                boolean cubes = true;
                for (int i = 0; i < part.size(); i++) {
                    BlockPos p = part.at(i);
                    var state = section.getBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15);
                    if (state.isAir()) continue;
                    if (!Materials.allowed(state.getBlock()))
                        throw new Problem("edit.material", p.toShortString());
                    if (cells.group(p) != null) throw new Problem("edit.volume_group");
                    if (material == null) material = state;
                    mix(i);
                    mix(Block.getId(state));
                    mix(cells.revision(p));
                    var mesh = WorldQueries.current(level, p).shape().mesh();
                    if (mesh != Mesh.CUBE) cubes = false;
                    local.put(Coordinates.v(p.subtract(box.min())), mesh);
                }
                if (cubes && local.size() == part.size()) full.add(part);
                else occupied.putAll(local);
            }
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
        if (full.size() == index.count()) return Body.box(V.ZERO, box.size());
        return Assembly.join(box.size(), meshes());
    }
}
