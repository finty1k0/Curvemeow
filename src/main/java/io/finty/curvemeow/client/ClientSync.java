package io.finty.curvemeow.client;

import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.Mpd;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class ClientSync {
    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void setup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(
                    () -> {
                        Wire.onReply(ClientSync::receive);
                        Wire.onGeometry(
                                page -> {
                                    var level = Minecraft.getInstance().level;
                                    var receiver = remote(page.id(), page.dimension());
                                    if (level != null && receiver != null)
                                        receiver.accept(level, page);
                                });
                    });
        }
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload e) {
        if (e.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel l) {
            Cells.of(l).unload(e.getChunk().getPos().toLong());
            var volume = Editor.INSTANCE.session.volume();
            if (volume != null && l == Minecraft.getInstance().level)
                volume.unload(e.getChunk().getPos());
        }
    }

    private static RemoteVolume remote(UUID id, String dimension) {
        var volume = Editor.INSTANCE.session.volume();
        if (volume == null || volume.remote() == null) return null;
        var remote = volume.remote();
        return remote.matches(id, dimension) ? remote : null;
    }

    public static void receive(Wire.Reply r) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || !WorldQueries.dim(level).equals(r.dimension())) return;
        var receiver = remote(r.id(), r.dimension());
        if (receiver != null) {
            receiver.reply(level, r);
            if (mc.player != null) mc.player.displayClientMessage(r.message(), true);
            return;
        }
        var cells = Cells.of(level);
        Map<BlockPos, Cells.Cell> prepared = new LinkedHashMap<>();
        for (var u : r.updates()) {
            var t = u.target();
            long key = ChunkPos.asLong(t.pos());
            if (r.snapshot() == null
                    && (cells.epoch(key) != t.epoch() || cells.revision(t.pos()) >= t.revision()))
                continue;
            prepared.put(
                    t.pos(),
                    u.text().isEmpty()
                            ? null
                            : new Cells.Cell(
                                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse(t.block())),
                                    Mpd.read(u.text()).design(),
                                    t.revision()));
        }
        Set<BlockPos> dirty = new HashSet<>(prepared.keySet());
        if (r.snapshot() != null) {
            dirty.addAll(cells.chunk(r.snapshot()).keySet());
            cells.unload(r.snapshot());
            cells.epoch(r.snapshot(), r.epoch());
        }
        for (var u : r.updates()) {
            var t = u.target();
            if (prepared.containsKey(t.pos()))
                cells.update(t.pos(), prepared.get(t.pos()), t.revision());
        }
        for (BlockPos p : dirty) {
            mc.levelRenderer.setBlocksDirty(
                    p.getX() - 1,
                    p.getY() - 1,
                    p.getZ() - 1,
                    p.getX() + 1,
                    p.getY() + 1,
                    p.getZ() + 1);
            level.getLightEngine().checkBlock(p);
        }
        if (!r.id().equals(Wire.PUSH) && mc.player != null) {
            if (r.status() == Wire.Status.PROGRESS) {
                mc.player.displayClientMessage(r.message(), true);
                return;
            }
            if (r.status() == Wire.Status.CONFLICT
                    && r.id().equals(Editor.INSTANCE.session.pending()))
                Editor.INSTANCE.focus.clear();
            Editor.INSTANCE.session.reply(r);
            mc.player.displayClientMessage(
                    Component.literal("Curvemeow · ").append(r.message()), true);
        }
    }
}
