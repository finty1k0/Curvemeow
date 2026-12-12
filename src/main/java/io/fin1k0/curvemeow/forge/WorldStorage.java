package io.fin1k0.curvemeow.forge;

import com.mojang.logging.LogUtils;

import io.fin1k0.curvemeow.storage.RegionStore;
import io.fin1k0.curvemeow.sync.Edits;
import io.fin1k0.curvemeow.templates.Mpd.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow")
public final class WorldStorage {
    private static final Map<ServerLevel, RegionStore> stores = new IdentityHashMap<>();

    public static RegionStore store(ServerLevel l) {
        return stores.computeIfAbsent(
                l,
                level -> {
                    var id = level.dimension().location();
                    var dir =
                            level.getServer()
                                    .getWorldPath(LevelResource.ROOT)
                                    .resolve("meshtiles")
                                    .resolve(id.getNamespace())
                                    .resolve(id.getPath());
                    return new RegionStore(dir);
                });
    }

    public static Region region(ServerLevel l, BlockPos p) {
        return Region.at(Edits.dim(l), p.getX(), p.getZ());
    }

    private static void report(ServerLevel l, Exception e) {
        LogUtils.getLogger().error("CurveMeow storage failure in {}", Edits.dim(l), e);
        for (var player : l.players())
            if (player.hasPermissions(2))
                player.sendSystemMessage(Component.literal("CurveMeow 存档异常 · " + e.getMessage()));
    }

    @SubscribeEvent
    public static void load(ChunkEvent.Load event) {
        if (!(event.getChunk() instanceof LevelChunk chunk)
                || !(chunk.getLevel() instanceof ServerLevel l)) return;
        loadChunk(l, chunk);
    }

    public static void loadChunk(ServerLevel l, LevelChunk chunk) {
        var cells = Cells.of(l);
        var pos = chunk.getPos();
        long key = pos.toLong();
        if (cells.epoch(key) != 0) return;
        cells.epoch(key, UUID.randomUUID().getLeastSignificantBits());
        try {
            var region = Region.at(Edits.dim(l), pos.getMinBlockX(), pos.getMinBlockZ());
            for (var entry : store(l).chunk(region, pos.x, pos.z).entrySet()) {
                BlockPos p = Edits.pos(entry.getKey());
                if (ChunkPos.asLong(p) != key) continue;
                var b = chunk.getBlockState(p).getBlock();
                var value = entry.getValue();
                if (!Cells.allowed(b)
                        || !BuiltInRegistries.BLOCK.getKey(b).toString().equals(value.block())) {
                    LogUtils.getLogger()
                            .warn("CurveMeow skipped mismatched {} at {}", value.block(), p);
                    continue;
                }
                cells.put(p, new Cells.Cell(b, value.design(), value.revision()));
            }
        } catch (RuntimeException e) {
            report(l, e);
        }
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload e) {
        if (e.getChunk() instanceof LevelChunk chunk && chunk.getLevel() instanceof ServerLevel l)
            Cells.of(l).unload(chunk.getPos().toLong());
    }

    public static void changed(ServerLevel l, Map<BlockPos, Cells.Cell> changes) {
        var store = store(l);
        for (BlockPos p : changes.keySet()) store.region(region(l, p));
        changes.forEach(
                (p, c) ->
                        store.change(
                                region(l, p),
                                Cells.v(p),
                                c == null
                                        ? null
                                        : new Entry(
                                                BuiltInRegistries.BLOCK
                                                        .getKey(c.block())
                                                        .toString(),
                                                c.revision(),
                                                c.design())));
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END
                && event.level instanceof ServerLevel l
                && stores.containsKey(l)) {
            try {
                stores.get(l).tick();
            } catch (RuntimeException e) {
                report(l, e);
            }
        }
    }

    @SubscribeEvent
    public static void save(LevelEvent.Save e) {
        if (e.getLevel() instanceof ServerLevel l && stores.containsKey(l)) {
            try {
                stores.get(l).flush();
            } catch (RuntimeException ex) {
                report(l, ex);
            }
        }
    }

    @SubscribeEvent
    public static void close(LevelEvent.Unload e) {
        if (e.getLevel() instanceof ServerLevel l && stores.containsKey(l)) {
            try {
                stores.remove(l).close();
            } catch (RuntimeException ex) {
                report(l, ex);
            }
        }
    }
}
