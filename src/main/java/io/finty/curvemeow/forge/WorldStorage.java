package io.finty.curvemeow.forge;

import com.mojang.logging.LogUtils;

import io.finty.curvemeow.storage.RegionStore;
import io.finty.curvemeow.templates.Mpd.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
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
        return Region.at(WorldQueries.dim(l), p.getX(), p.getZ());
    }

    private static void report(ServerLevel l, Exception e) {
        LogUtils.getLogger().error("Curvemeow storage failure in {}", WorldQueries.dim(l), e);
        for (var player : l.players())
            if (player.hasPermissions(2)) player.sendSystemMessage(Messages.text("error.storage"));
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
            var region = Region.at(WorldQueries.dim(l), pos.getMinBlockX(), pos.getMinBlockZ());
            for (var entry : store(l).chunk(region, pos.x, pos.z).entrySet()) {
                BlockPos p = WorldQueries.pos(entry.getKey());
                if (ChunkPos.asLong(p) != key) continue;
                var b = chunk.getBlockState(p).getBlock();
                var value = entry.getValue();
                if (!Materials.allowed(b)
                        || !BuiltInRegistries.BLOCK.getKey(b).toString().equals(value.block())) {
                    LogUtils.getLogger()
                            .warn("Curvemeow skipped mismatched {} at {}", value.block(), p);
                    continue;
                }
                cells.group(p, value.group());
                if (value.design().equals(io.finty.curvemeow.templates.Design.CUBE))
                    cells.update(p, null, value.revision());
                else
                    cells.put(
                            p,
                            new Cells.Cell(b, value.design(), value.revision(), value.surface()));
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
        Cells cells = Cells.of(l);
        changes.forEach(
                (p, c) -> {
                    Group group = cells.group(p);
                    var block = l.getBlockState(p).getBlock();
                    var entry =
                            c == null && group == null
                                    ? null
                                    : new Entry(
                                            BuiltInRegistries.BLOCK.getKey(block).toString(),
                                            cells.revision(p) + 1,
                                            c == null
                                                    ? io.finty.curvemeow.templates.Design.CUBE
                                                    : c.design(),
                                            group,
                                            c == null ? null : c.surface());
                    store.change(region(l, p), Coordinates.v(p), entry);
                });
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
