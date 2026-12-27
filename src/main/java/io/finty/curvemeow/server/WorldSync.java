package io.finty.curvemeow.server;

import static io.finty.curvemeow.forge.WorldQueries.*;
import static io.finty.curvemeow.sync.Wire.*;

import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.forge.WorldStorage;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.*;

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
                CellVersion.at(l, p),
                c == null ? new byte[0] : ModelBinary.encode(c.design()),
                c == null ? null : c.surface());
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

    // setBlock calls ChunkMixin synchronously. A batch publishes its own final state.
    private static final ThreadLocal<Map.Entry<ServerLevel, BlockPos>> placing =
            new ThreadLocal<>();

    public static boolean staging(ServerLevel level, BlockPos pos) {
        var value = placing.get();
        return value != null && value.getKey() == level && value.getValue().equals(pos);
    }

    static void place(
            ServerLevel level,
            BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state) {
        if (level.getBlockState(pos).equals(state)) return;
        if (placing.get() != null) throw new IllegalStateException("Nested placement");
        placing.set(Map.entry(level, pos));
        try {
            if (!level.setBlock(
                            pos,
                            state,
                            net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                                    | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE)
                    || !level.getBlockState(pos).equals(state))
                throw new IllegalArgumentException("Could not place " + pos);
        } finally {
            placing.remove();
        }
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
