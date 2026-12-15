package io.fin1k0.curvemeow.forge;

import net.minecraftforge.common.ForgeConfigSpec;

/** Display preferences belong to this client, independent of the world and server. */
public final class ClientConfig {
    public static final int MIN_WIDTH = 1, MAX_WIDTH = 6, DEFAULT_WIDTH = 3;
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue MARKER_WIDTH;

    static {
        var builder = new ForgeConfigSpec.Builder();
        MARKER_WIDTH =
                builder.comment("Width of grid, corner and control point crosses in screen pixels.")
                        .defineInRange("editor.markerWidth", DEFAULT_WIDTH, MIN_WIDTH, MAX_WIDTH);
        SPEC = builder.build();
    }

    private ClientConfig() {}
}
