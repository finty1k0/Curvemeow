package io.finty.curvemeow.server;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.forge.ServerConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * A task works on one column at a time. Poll from the level thread and retry next tick when it is
 * not ready. Tickets never force ticking, and only our own ticket is ever removed.
 */
@Mod.EventBusSubscriber(modid = "curvemeow")
final class ChunkWindow implements ChunkAccess {
    private static final TicketType<ChunkPos> TYPE =
            TicketType.create("curvemeow_selection", Comparator.comparingLong(ChunkPos::toLong));
    private static final Map<ServerLevel, Pool> pools = new IdentityHashMap<>();
    private static final int LOAD_TIMEOUT = 1200;

    private static final class Pool {
        final Map<ChunkPos, Set<ChunkWindow>> users = new HashMap<>();
        long tick = Long.MIN_VALUE;
        int issued;

        boolean reserve(ServerLevel level, ChunkPos column, ChunkWindow window) {
            var existing = users.get(column);
            if (existing == null) {
                long now = level.getGameTime();
                if (tick != now) {
                    tick = now;
                    issued = 0;
                }
                if (users.size() >= ServerConfig.MAX_TICKETS.get()
                        || issued >= ServerConfig.NEW_TICKETS.get()) return false;
                level.getChunkSource().addRegionTicket(TYPE, column, 0, column, false);
                issued++;
                existing = new HashSet<>();
                users.put(column, existing);
            }
            existing.add(window);
            return true;
        }

        void releaseIf(java.util.function.Predicate<ChunkWindow> predicate) {
            var expired = new ArrayList<ChunkWindow>();
            for (var group : users.values())
                for (var window : group) if (predicate.test(window)) expired.add(window);
            expired.forEach(ChunkWindow::close);
        }
    }

    private ServerLevel level;
    private ChunkPos held;
    private UUID owner;
    private long lastUse, requested;

    private static boolean ready(ServerLevel level, ChunkPos at) {
        return level.getChunkSource().getChunkNow(at.x, at.z) != null
                && Cells.of(level).epoch(at.toLong()) != 0;
    }

    @Override
    public boolean acquire(ServerPlayer player, BlockPos target) {
        var world = player.serverLevel();
        if (!world.getServer().isSameThread())
            throw new IllegalStateException("Server thread required");
        if (!player.isCreative() || !player.isAlive()) throw new Problem("edit.mode");
        if (!world.isInWorldBounds(target) || !world.getWorldBorder().isWithinBounds(target))
            throw new Problem("edit.bounds");
        if (!world.mayInteract(player, target)) throw new Problem("edit.access");
        var at = new ChunkPos(target);
        long now = world.getGameTime();
        if (held != null && (level != world || !owner.equals(player.getUUID()) || !held.equals(at)))
            close();
        if (held != null) {
            if (!ServerConfig.remote(player)) {
                close();
                throw new Problem("edit.remote_disabled");
            }
            lastUse = now;
            if (ready(world, at)) return true;
            if (now - requested >= LOAD_TIMEOUT) {
                close();
                throw new Problem("edit.load_timeout", at);
            }
            return false;
        }

        // A naturally loaded column can be used immediately on this tick, without a ticket.
        var pool = pools.computeIfAbsent(world, key -> new Pool());
        if (ready(world, at) && !pool.users.containsKey(at)) return true;
        if (!ServerConfig.remote(player)) throw new Problem("edit.remote_disabled");
        if (!pool.reserve(world, at, this)) return false;
        held = at;
        owner = player.getUUID();
        level = world;
        lastUse = requested = now;
        return ready(world, at);
    }

    @Override
    public void close() {
        if (held == null) return;
        var pool = pools.get(level);
        var group = pool.users.get(held);
        group.remove(this);
        if (group.isEmpty()) {
            level.getChunkSource().removeRegionTicket(TYPE, held, 0, held, false);
            pool.users.remove(held);
        }
        held = null;
        level = null;
        owner = null;
    }

    static int active(ServerLevel world) {
        var pool = pools.get(world);
        return pool == null ? 0 : pool.users.size();
    }

    @SubscribeEvent
    public static void expire(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel world))
            return;
        var pool = pools.get(world);
        if (pool != null && !pool.users.isEmpty())
            pool.releaseIf(w -> world.getGameTime() - w.lastUse > 2);
    }

    private static void disconnect(PlayerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        for (var pool : pools.values()) pool.releaseIf(w -> w.owner.equals(player.getUUID()));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        disconnect(event);
    }

    @SubscribeEvent
    public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        disconnect(event);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel world) {
            var pool = pools.get(world);
            if (pool != null) pool.releaseIf(w -> true);
            pools.remove(world);
        }
    }
}
