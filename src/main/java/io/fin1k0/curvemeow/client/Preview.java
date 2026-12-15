package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.forge.CellVersion;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;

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
        Component label) {
    Preview {
        versions = List.copyOf(versions);
        meshes = Collections.unmodifiableMap(new LinkedHashMap<>(meshes));
    }

    Wire.Request request(UUID id, String dimension) {
        return new Wire.Request(id, dimension, action, versions, payload);
    }
}
