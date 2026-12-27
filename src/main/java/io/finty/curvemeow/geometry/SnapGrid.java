package io.finty.curvemeow.geometry;

import java.util.List;

/** Supported point snapping intervals, expressed in divisions per block. */
public final class SnapGrid {
    public static final int DEFAULT = 4;
    public static final List<Integer> RESOLUTIONS = List.of(2, 4, 8, 16);

    private SnapGrid() {}

    public static int cycle(int current, int direction) {
        int index = RESOLUTIONS.indexOf(current);
        return RESOLUTIONS.get(Math.floorMod(index + direction, RESOLUTIONS.size()));
    }
}
