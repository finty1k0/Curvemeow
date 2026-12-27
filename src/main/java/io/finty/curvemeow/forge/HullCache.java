package io.finty.curvemeow.forge;

import io.finty.curvemeow.collision.Hull;
import io.finty.curvemeow.geometry.Mesh;

import java.util.*;

public final class HullCache {
    private HullCache() {}

    private static final Map<Mesh, Hull> CACHE =
            new LinkedHashMap<>(256, .75f, true) {
                protected boolean removeEldestEntry(Map.Entry<Mesh, Hull> entry) {
                    return size() > 256;
                }
            };

    public static Hull hull(Mesh mesh) {
        synchronized (CACHE) {
            var hit = CACHE.get(mesh);
            if (hit != null) return hit;
        }
        // Never block the server's collision queries on a client worker building a BVH.
        var built = new Hull(mesh);
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(mesh, k -> built);
        }
    }
}
