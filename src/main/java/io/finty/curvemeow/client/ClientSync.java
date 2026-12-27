package io.finty.curvemeow.client;

import io.finty.curvemeow.collision.Hull;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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
import java.util.concurrent.*;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class ClientSync {
    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void setup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> Wire.onReply(ClientSync::enqueue));
        }
    }

    private static final ExecutorService workers =
            Executors.newFixedThreadPool(
                    2,
                    r -> {
                        Thread t = new Thread(r, "Curvemeow model decoder");
                        t.setDaemon(true);
                        return t;
                    });
    private static final ArrayDeque<Page> queue = new ArrayDeque<>();
    private static final Map<Long, Long> unloaded = new HashMap<>();
    private static long sequence;
    private static ClientLevel world;
    private static int running;

    private record Model(Design design, Hull hull, float fill, Surface.Binding binding) {}

    private record Decoded(Wire.Incoming message, List<Model> models, List<Design> remote) {}

    private static final class Page {
        final long order = ++sequence;
        byte[] bytes;
        CompletableFuture<Decoded> ready;
        final Map<Long, Set<Long>> touched = new HashMap<>();
        int cursor;
        boolean started;

        Page(byte[] bytes) {
            this.bytes = bytes;
        }
    }

    private static void enqueue(byte[] bytes) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (world != level) {
            reset();
            world = level;
        }
        queue.addLast(new Page(bytes));
        launch();
    }

    private static void launch() {
        // Keep queued messages compressed. Only the first few pages may materialize meshes.
        if (running >= 4) return;
        for (var page : queue) {
            if (page.ready != null) continue;
            var bytes = page.bytes;
            page.bytes = null;
            page.ready = CompletableFuture.supplyAsync(() -> decode(bytes), workers);
            if (++running == 4) break;
        }
    }

    private static void reset() {
        for (var page : queue) if (page.ready != null) page.ready.cancel(false);
        queue.clear();
        ClientGeometry.clear();
        unloaded.clear();
        running = 0;
        world = null;
    }

    private static Decoded decode(byte[] bytes) {
        try {
            var message = Wire.decode(bytes);
            var models = new ArrayList<Model>();
            var remote = new ArrayList<Design>();
            if (message instanceof Wire.Reply reply) {
                // Identical blocks in a page share validation and collision work.
                var shared = new HashMap<java.nio.ByteBuffer, Model>();
                for (var u : reply.updates()) {
                    if (u.data().length == 0) {
                        models.add(null);
                        continue;
                    }
                    var key = java.nio.ByteBuffer.wrap(u.data());
                    var model = shared.get(key);
                    if (model == null) {
                        var d = ModelBinary.decode(u.data());
                        var mesh = d.shape().mesh();
                        model =
                                new Model(
                                        d,
                                        HullCache.hull(mesh),
                                        mesh.solid() ? (float) Math.min(1, mesh.volume()) : 0,
                                        null);
                        shared.put(key, model);
                    }
                    var link = u.binding();
                    if (link != null
                            && link.matches(Coordinates.v(u.target().pos()), model.design()))
                        model = new Model(model.design(), model.hull(), model.fill(), link);
                    models.add(model);
                }
            } else if (message instanceof Wire.Geometry page) {
                for (var r : page.rows())
                    if (r.cell() >= 0) remote.add(ModelBinary.decode(r.data()));
            }
            return new Decoded(message, models, remote);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @SubscribeEvent
    public static void leave(net.minecraftforge.event.level.LevelEvent.Unload e) {
        if (e.getLevel() == world) reset();
    }

    @SubscribeEvent
    public static void frame(net.minecraftforge.event.TickEvent.RenderTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.START) return;
        if (world != Minecraft.getInstance().level) {
            reset();
            return;
        }
        long stop = System.nanoTime() + 1_500_000L;
        while (!queue.isEmpty()) {
            var page = queue.getFirst();
            if (!page.ready.isDone()) break;
            try {
                if (!apply(page, page.ready.join(), stop)) break;
            } catch (RuntimeException ex) {
                com.mojang.logging.LogUtils.getLogger().warn("Curvemeow client page rejected", ex);
            }
            queue.removeFirst();
            running--;
            launch();
            if (System.nanoTime() >= stop) break;
        }
        if (world != null) ClientGeometry.tick(world);
        if (!unloaded.isEmpty()) {
            long through = queue.isEmpty() ? Long.MAX_VALUE : queue.getFirst().order - 1;
            unloaded.values().removeIf(v -> v <= through);
        }
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload e) {
        if (e.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel l) {
            long key = e.getChunk().getPos().toLong();
            if (world == l && !queue.isEmpty()) unloaded.put(key, sequence);
            if (world == l) ClientGeometry.unload(l, key);
            Cells.of(l).unload(key);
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

    private static boolean apply(Page page, Decoded decoded, long deadline) {
        if (decoded.message() instanceof Wire.Geometry g) {
            var v = remote(g.id(), g.dimension());
            if (v != null) v.accept(world, g, decoded.remote().iterator());
            return true;
        }
        var r = (Wire.Reply) decoded.message();
        if (!WorldQueries.dim(world).equals(r.dimension())) return true;
        var mc = Minecraft.getInstance();
        var level = world;
        var receiver = remote(r.id(), r.dimension());
        if (receiver != null) {
            receiver.reply(level, r);
            if (mc.player != null) mc.player.displayClientMessage(r.message(), true);
            return true;
        }
        var cells = Cells.of(level);
        Set<BlockPos> dirty = new HashSet<>();
        if (!page.started && r.snapshot() != null) {
            long key = r.snapshot();
            if (unloaded.getOrDefault(key, 0L) >= page.order) return true;
            dirty.addAll(cells.chunk(key).keySet());
            cells.unload(key);
            cells.epoch(key, r.epoch());
        }
        page.started = true;
        while (page.cursor < r.updates().size()) {
            var u = r.updates().get(page.cursor);
            var model = decoded.models().get(page.cursor++);
            var t = u.target();
            long key = ChunkPos.asLong(t.pos());
            if (unloaded.getOrDefault(key, 0L) >= page.order
                    || cells.epoch(key) != t.epoch()
                    || (r.snapshot() == null && cells.revision(t.pos()) >= t.revision())) continue;
            var cell =
                    model == null
                            ? null
                            : new Cells.Cell(
                                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse(t.block())),
                                    model.design(),
                                    t.revision(),
                                    model.hull(),
                                    model.fill(),
                                    model.binding());
            cells.update(t.pos(), cell, t.revision());
            dirty.add(t.pos());
            if (dirty.size() >= 128 || System.nanoTime() >= deadline) break;
        }
        ClientGeometry.changed(cells, dirty);
        var sections = new HashSet<Long>();
        for (var p : dirty) {
            sections.add(
                    net.minecraft.core.SectionPos.asLong(
                            p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4));
            level.getLightEngine().checkBlock(p);
        }
        for (long section : sections) {
            var p = net.minecraft.core.SectionPos.of(section).origin();
            page.touched.computeIfAbsent(ChunkPos.asLong(p), k -> new HashSet<>()).add(section);
            mc.levelRenderer.setBlocksDirty(
                    p.getX() - 1,
                    p.getY() - 1,
                    p.getZ() - 1,
                    p.getX() + 16,
                    p.getY() + 16,
                    p.getZ() + 16);
        }
        if (page.cursor < r.updates().size()) return false;
        page.touched.keySet().removeIf(k -> unloaded.getOrDefault(k, 0L) >= page.order);
        var reset =
                r.snapshot() != null && unloaded.getOrDefault(r.snapshot(), 0L) < page.order
                        ? r.snapshot()
                        : null;
        ClientGeometry.notifyChanges(level, page.touched, reset);
        receive(r);
        return true;
    }

    /** Called in packet order after the entire page is visible to the world and listeners. */
    private static void receive(Wire.Reply r) {
        var mc = Minecraft.getInstance();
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
