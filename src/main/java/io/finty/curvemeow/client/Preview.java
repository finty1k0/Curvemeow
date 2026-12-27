package io.finty.curvemeow.client;

import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.*;

/** A single immutable proposal for both overlay drawing and network submission. */
record Preview(
        Action action,
        String payload,
        List<CellVersion> versions,
        Map<BlockPos, Mesh> meshes,
        boolean removal,
        Component label,
        Map<Long, Map<BlockPos, Mesh>> sections) {
    Preview(
            Action action,
            String payload,
            List<CellVersion> versions,
            Map<BlockPos, Mesh> meshes,
            boolean removal,
            Component label) {
        this(action, payload, versions, meshes, removal, label, index(meshes));
    }

    private static Map<Long, Map<BlockPos, Mesh>> index(Map<BlockPos, Mesh> meshes) {
        if (meshes.size() <= 256) return Map.of();
        var parts = new HashMap<Long, Map<BlockPos, Mesh>>();
        meshes.forEach(
                (p, m) ->
                        parts.computeIfAbsent(
                                        net.minecraft.core.SectionPos.of(p).asLong(),
                                        k -> new LinkedHashMap<>())
                                .put(p, m));
        return parts;
    }

    void nearby(V eye, int radius, java.util.function.BiConsumer<BlockPos, Mesh> draw) {
        if (sections.isEmpty()) {
            meshes.forEach(draw);
            return;
        }
        for (int x = ((int) Math.floor(eye.x()) - radius) >> 4;
                x <= ((int) Math.floor(eye.x()) + radius) >> 4;
                x++)
            for (int y = ((int) Math.floor(eye.y()) - radius) >> 4;
                    y <= ((int) Math.floor(eye.y()) + radius) >> 4;
                    y++)
                for (int z = ((int) Math.floor(eye.z()) - radius) >> 4;
                        z <= ((int) Math.floor(eye.z()) + radius) >> 4;
                        z++) {
                    var section = sections.get(net.minecraft.core.SectionPos.asLong(x, y, z));
                    if (section != null)
                        section.forEach(
                                (p, m) -> {
                                    if (p.distToCenterSqr(eye.x(), eye.y(), eye.z())
                                            < radius * radius) draw.accept(p, m);
                                });
                }
    }

    Preview {
        versions = List.copyOf(versions);
        meshes = Collections.unmodifiableMap(new LinkedHashMap<>(meshes));
    }

    Wire.Request request(UUID id, String dimension) {
        return new Wire.Request(id, dimension, action, versions, payload);
    }
}
