package io.finty.curvemeow.server;

import io.finty.curvemeow.forge.ServerConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * One temporary column per job, sharing the editor's dimension ticket pool. All methods must run on
 * the server thread. Loading can generate terrain. Never hold a chunk reference across ticks, even
 * when acquisition succeeds.
 */
public interface ChunkAccess extends AutoCloseable {
    static ChunkAccess open() {
        return new ChunkWindow();
    }

    /** Whether the server currently permits the player to request missing columns. */
    static boolean permitted(ServerPlayer player) {
        return ServerConfig.remote(player);
    }

    /**
     * Check access and wait for both the chunk and its model data. Return false to retry on the
     * next tick. Moving to another column releases the previous ticket. A ready column may still
     * require individual block permission checks. Invalid targets, denial and timeout throw {@link
     * io.finty.curvemeow.diagnostic.Problem}.
     */
    boolean acquire(ServerPlayer player, BlockPos target);

    /** Release this job's reference. Idempotent, including after expiry or disconnect. */
    @Override
    void close();
}
