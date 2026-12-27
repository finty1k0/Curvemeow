package io.finty.curvemeow.forge;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.ForgeConfigSpec;

/** Server policy is evaluated before requesting a chunk, including on replay. */
public final class ServerConfig {
    public enum Access {
        OFF,
        OWNER,
        CREATIVE
    }

    public static final ForgeConfigSpec.EnumValue<Access> REMOTE;
    public static final ForgeConfigSpec.IntValue MAX_TICKETS;
    public static final ForgeConfigSpec.IntValue NEW_TICKETS;
    public static final ForgeConfigSpec SPEC;

    static {
        var builder = new ForgeConfigSpec.Builder();
        builder.push("selection");
        REMOTE =
                builder.comment(
                                "Temporary chunk loading may generate terrain. OWNER allows only"
                                    + " the singleplayer owner. CREATIVE also allows creative"
                                    + " players on servers.")
                        .defineEnum("remoteAccess", Access.OWNER);
        MAX_TICKETS =
                builder.comment(
                                "Maximum target columns held by Curvemeow per dimension. Minecraft"
                                    + " may also load neighbors.")
                        .defineInRange("maxTickets", 8, 1, 64);
        NEW_TICKETS =
                builder.comment("Maximum new target columns requested per dimension per tick.")
                        .defineInRange("ticketsPerTick", 2, 1, 16);
        builder.pop();
        SPEC = builder.build();
    }

    public static boolean remote(ServerPlayer player) {
        return player.isCreative()
                && player.isAlive()
                && switch (REMOTE.get()) {
                    case OFF -> false;
                    case OWNER ->
                            player.serverLevel()
                                    .getServer()
                                    .isSingleplayerOwner(player.getGameProfile());
                    case CREATIVE -> true;
                };
    }

    private ServerConfig() {}
}
