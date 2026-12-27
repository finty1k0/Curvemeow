package io.finty.curvemeow.forge;

import io.finty.curvemeow.geometry.SnapGrid;

import net.minecraftforge.common.ForgeConfigSpec;

/** Display preferences belong to this client, independent of the world and server. */
public final class ClientConfig {
    public static final int MIN_WIDTH = 1, MAX_WIDTH = 6, DEFAULT_WIDTH = 3;
    public static final int MIN_DOT = 1, MAX_DOT = 12, DEFAULT_DOT = 6;
    public static final ForgeConfigSpec.BooleanValue SQUARE_DOTS;
    public static final ForgeConfigSpec.IntValue DOT_SIZE;
    public static final ForgeConfigSpec.BooleanValue GRID_VISIBLE;
    public static final ForgeConfigSpec.ConfigValue<Integer> GRID_RESOLUTION;
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue MARKER_WIDTH;

    static {
        var builder = new ForgeConfigSpec.Builder();
        MARKER_WIDTH =
                builder.comment("Width of grid, corner and control point crosses in screen pixels.")
                        .defineInRange("editor.markerWidth", DEFAULT_WIDTH, MIN_WIDTH, MAX_WIDTH);
        SQUARE_DOTS =
                builder.comment("Show square dots instead of crosses at editor points.")
                        .define("editor.squareDots", false);
        DOT_SIZE =
                builder.comment("Side length of square markers in screen pixels.")
                        .defineInRange("editor.dotSize", DEFAULT_DOT, MIN_DOT, MAX_DOT);
        GRID_VISIBLE =
                builder.comment("Show guides on the surface of the selected block.")
                        .define("editor.gridVisible", true);
        GRID_RESOLUTION =
                builder.comment("Grid divisions per block for snapping and guides.")
                        .defineInList(
                                "editor.gridResolution", SnapGrid.DEFAULT, SnapGrid.RESOLUTIONS);
        SPEC = builder.build();
    }

    private ClientConfig() {}
}
