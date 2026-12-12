package io.fin1k0.curvemeow.server;

import static io.fin1k0.curvemeow.forge.WorldQueries.*;
import static io.fin1k0.curvemeow.sync.Wire.*;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.WorldStorage;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow")
public final class WorldSync {
    private static Update update(ServerLevel l, BlockPos p) {
        var c = Cells.of(l).at(p);
        return new Update(
                Target.at(l, p),
                c == null ? "" : Mpd.template(c.design(), !c.design().history().isEmpty()));
    }

    @SubscribeEvent
    public static void watch(ChunkWatchEvent.Watch event) {
        var l = event.getLevel();
        var cells = Cells.of(l);
        long key = event.getPos().toLong();
        if (cells.epoch(key) == 0) WorldStorage.loadChunk(l, event.getChunk());
        List<Update> updates = cells.positions(key).stream().map(p -> update(l, p)).toList();
        Wire.send(
                event.getPlayer(),
                new Reply(
                        PUSH,
                        dim(l),
                        Component.empty(),
                        Status.OK,
                        key,
                        cells.epoch(key),
                        updates));
    }

    public static void publish(ServerLevel l, Map<BlockPos, Cells.Cell> changes) {
        var cells = Cells.of(l);
        WorldStorage.changed(l, changes);
        changes.forEach((p, c) -> cells.update(p, c, cells.revision(p) + 1));
        Map<ServerPlayer, List<Update>> batches = new HashMap<>();
        for (var p : changes.keySet()) {
            var u = update(l, p);
            l.getChunkSource().getLightEngine().checkBlock(p);
            for (var player : l.getChunkSource().chunkMap.getPlayers(new ChunkPos(p), false))
                batches.computeIfAbsent(player, k -> new ArrayList<>()).add(u);
        }
        batches.forEach(
                (player, list) ->
                        Wire.send(
                                player,
                                new Reply(
                                        PUSH,
                                        dim(l),
                                        Component.empty(),
                                        Status.OK,
                                        null,
                                        0,
                                        list)));
    }
}
