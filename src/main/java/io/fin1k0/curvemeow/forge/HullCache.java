package io.fin1k0.curvemeow.forge;

import io.fin1k0.curvemeow.collision.Hull;
import io.fin1k0.curvemeow.geometry.Mesh;

import java.util.*;

public final class HullCache {
    private HullCache() {}

    private static final Map<Mesh, Hull> CACHE =
            new LinkedHashMap<>(256, .75f, true) {
                protected boolean removeEldestEntry(Map.Entry<Mesh, Hull> entry) {
                    return size() > 256;
                }
            };

    public static synchronized Hull hull(Mesh mesh) {
        return CACHE.computeIfAbsent(mesh, Hull::new);
    }
}
