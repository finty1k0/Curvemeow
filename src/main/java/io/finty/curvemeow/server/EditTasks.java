package io.finty.curvemeow.server;

import com.mojang.logging.LogUtils;

import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.server.BatchEdits.*;

import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** World writes and history changes run only at the end of a server tick. */
@Mod.EventBusSubscriber(modid = "curvemeow")
public final class EditTasks {
    public record Progress(
            UUID id,
            String state,
            int sections,
            int completed,
            int changed,
            int total,
            String error) {
        public boolean done() {
            return state.equals("completed") || state.equals("cancelled") || state.equals("failed");
        }
    }

    private static final Map<ServerLevel, Map<UUID, Queue>> levels = new IdentityHashMap<>();

    private static final class Queue {
        Job active;
        External external;
        boolean cancel, paused;
        final LinkedHashMap<UUID, Progress> finished = new LinkedHashMap<>();
        final ArrayDeque<Path> recover = new ArrayDeque<>();
        boolean checked;
    }

    private static Queue queue(ServerPlayer p) {
        if (!p.serverLevel().getServer().isSameThread())
            throw new IllegalStateException("Server thread required");
        return levels.computeIfAbsent(p.serverLevel(), k -> new HashMap<>())
                .computeIfAbsent(p.getUUID(), k -> new Queue());
    }

    public static boolean busy(ServerPlayer p) {
        var q = queue(p);
        return q.active != null || q.external != null;
    }

    public static List<Progress> list(ServerPlayer p) {
        var q = queue(p);
        var result = new ArrayList<>(q.finished.values());
        if (q.active != null) result.add(q.active.info());
        if (q.external != null) result.add(q.external.info());
        Collections.reverse(result);
        return result;
    }

    public static Progress control(ServerPlayer p, UUID id, String command) {
        var q = queue(p);
        if (q.external != null && id.equals(q.external.info().id())) {
            if (command.equals("cancel")) q.cancel = true;
            if (command.equals("resume")) q.paused = false;
            return q.external.info();
        }
        var j = q.active;
        if (j != null && j.id.equals(id)) {
            if (command.equals("cancel")) j.cancel = true;
            if (command.equals("resume")) j.paused = false;
            return j.info();
        }
        var status = q.finished.get(id);
        if (status == null) throw new IllegalArgumentException("Unknown task in this dimension");
        return status;
    }

    /** Let integrations retain their own change recorder and history backend. */
    public interface External {
        Progress info();

        void tick(ServerPlayer p, boolean cancel);

        /** Called on the server thread after the external writer has released the queue. */
        default void finished(ServerPlayer player) {}
    }

    public static UUID submitExternal(ServerPlayer p, External task) {
        EditHistory.checkWrite(p, null);
        var q = queue(p);
        scan(p, q);
        if (!p.isCreative() || !q.recover.isEmpty())
            throw new IllegalStateException("Cannot start edit");
        q.external = Objects.requireNonNull(task);
        q.cancel = q.paused = false;
        return task.info().id();
    }

    static UUID start(
            ServerPlayer p,
            Plan plan,
            UUID group,
            Consumer<EditHistory.Transaction> commit,
            Consumer<Progress> callback) {
        if (!p.isCreative()
                || plan.after().isEmpty()
                || !plan.dimension().equals(WorldQueries.dim(p.serverLevel()))
                || !plan.actor().equals(p.getUUID()))
            throw new IllegalArgumentException("Invalid plan");
        var q = queue(p);
        if (q.active != null) throw new IllegalStateException("Task busy");
        scan(p, q);
        if (!q.recover.isEmpty()) throw new IllegalStateException("Recovering an interrupted edit");
        BatchEdits.groups(p.serverLevel(), plan);
        q.active = new Job(plan, group, commit, callback);
        return q.active.id;
    }

    private static void scan(ServerPlayer p, Queue q) {
        if (q.checked) return;
        var path = EditJournal.directory(p);
        if (Files.isDirectory(path))
            try (var paths = Files.list(path)) {
                paths.filter(f -> f.getFileName().toString().endsWith(".undo"))
                        .sorted()
                        .forEach(q.recover::add);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        q.checked = true;
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        VolumeJobs.tick(p);
        advance(p);
    }

    @SubscribeEvent
    public static void logout(
            net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) VolumeJobs.leave(player);
    }

    @SubscribeEvent
    public static void changeDimension(
            net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) VolumeJobs.leave(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel l) {
            levels.remove(l);
            VolumeJobs.unload(l);
        }
    }

    static void advance(ServerPlayer p) {
        var q = queue(p);
        if (q.external != null) {
            if (!p.isCreative() || !p.isAlive() || q.paused && !q.cancel) return;
            try {
                q.external.tick(p, q.cancel);
                var info = q.external.info();
                q.paused = info.state().equals("paused");
                if (info.done()) {
                    q.finished.put(info.id(), info);
                    var finished = q.external;
                    q.external = null;
                    try {
                        finished.finished(p);
                    } catch (RuntimeException failure) {
                        LogUtils.getLogger().error("External edit callback failed", failure);
                    }
                    if (q.finished.size() > 32)
                        q.finished.remove(q.finished.keySet().iterator().next());
                }
            } catch (RuntimeException failure) {
                q.cancel = true;
                LogUtils.getLogger().error("External edit failed", failure);
            }
            return;
        }
        if (q.active == null) {
            if (!p.isCreative()) return;
            try {
                scan(p, q);
                if (!q.recover.isEmpty()) q.active = new Job(q.recover.remove());
                else return;
            } catch (RuntimeException ex) {
                LogUtils.getLogger().error("Cannot recover Curvemeow transaction", ex);
                return;
            }
        }
        var j = q.active;
        if (!p.isAlive() || !p.isCreative()) {
            j.paused = true;
            j.window.close();
            return;
        }
        try {
            j.step(p);
        } catch (RuntimeException failure) {
            j.window.close();
            if (j.rollback) {
                j.paused = true;
                j.error = failure.toString();
                return;
            }
            j.error = failure.toString();
            j.rollback = true;
            j.paused = false;
        }
        if (j.done || j.paused) j.window.close();
        if (!j.done) return;
        q.active = null;
        var info = j.info();
        q.finished.put(info.id(), info);
        if (q.finished.size() > 32) q.finished.remove(q.finished.keySet().iterator().next());
        try {
            j.callback.accept(info);
        } catch (RuntimeException e) {
            LogUtils.getLogger().error("Edit callback failed", e);
        }
    }

    private static final class Job {
        final UUID id = UUID.randomUUID();
        final ChunkWindow window = new ChunkWindow();
        boolean waiting;
        final Plan plan;
        final List<Plan> pages;
        final UUID group;
        final Consumer<EditHistory.Transaction> commit;
        final Consumer<Progress> callback;
        final Map<BlockPos, Snapshot> observed = new LinkedHashMap<>();
        final ArrayDeque<EditJournal.Change> applied = new ArrayDeque<>();
        final int sections;
        int checked, written, verified, completed;
        boolean paused, rollback, cancel, done;
        String error;
        Path journal;
        CompletableFuture<Path> saving;
        CompletableFuture<List<EditJournal.Change>> recovery;

        Job(
                Plan plan,
                UUID group,
                Consumer<EditHistory.Transaction> commit,
                Consumer<Progress> callback) {
            this.plan = plan;
            this.group = group;
            this.commit = commit;
            this.callback = callback;
            pages = BatchEdits.parts(plan);
            sections = (int) pages.stream().map(Job::section).distinct().count();
        }

        Job(Path path) {
            journal = path;
            rollback = true;
            cancel = true;
            plan = null;
            pages = List.of();
            group = null;
            commit = null;
            callback = i -> {};
            sections = 0;
            recovery = CompletableFuture.supplyAsync(() -> EditJournal.load(path));
        }

        static long section(Plan page) {
            return SectionPos.of(page.before().keySet().iterator().next()).asLong();
        }

        Progress info() {
            var status =
                    done
                            ? (error != null ? "failed" : cancel ? "cancelled" : "completed")
                            : paused
                                    ? "paused"
                                    : rollback
                                            ? "rolling_back"
                                            : cancel
                                                    ? "cancelling"
                                                    : journal == null
                                                            ? "validating"
                                                            : written < pages.size()
                                                                    ? "applying"
                                                                    : "verifying";
            if (waiting && !done && !paused) status = rollback ? "loading_rollback" : "loading";
            return new Progress(
                    id,
                    status,
                    sections,
                    completed,
                    applied.size(),
                    plan == null ? 0 : plan.after().size(),
                    error);
        }

        void step(ServerPlayer p) {
            waiting = false;
            var level = p.serverLevel();
            long stop = System.nanoTime() + 3000000L;
            if (recovery != null) {
                if (!recovery.isDone()) return;
                applied.addAll(recovery.join());
                recovery = null;
            }
            if (saving != null) {
                if (!saving.isDone()) return;
                var ready = saving;
                saving = null;
                journal = ready.join();
            }
            if (cancel) rollback = true;
            if (rollback) {
                int budget = MAX_TARGETS;
                while (!applied.isEmpty() && budget-- > 0) {
                    var change = applied.peek();
                    var pos = change.pos();
                    if (!loaded(p, pos)) return;
                    var now = BatchEdits.read(p, pos);
                    if (now.state().equals(change.after())
                            && (!observed.containsKey(pos)
                                    || observed.get(pos).matchesReload(now))) {
                        BatchEdits.publish(level, Map.of(pos, change.before()));
                    } else if (!now.state().equals(change.before()))
                        error = "External change preserved at " + pos.toShortString();
                    applied.pop();
                    if (System.nanoTime() >= stop) return;
                }
                clear();
                done = true;
                return;
            }
            if (paused) return;
            if (checked < pages.size()) {
                do {
                    var page = pages.get(checked);
                    if (!loaded(p, page.before().keySet().iterator().next())) return;
                    BatchEdits.validatePart(p, page, true);
                    checked++;
                } while (checked < pages.size() && System.nanoTime() < stop);
                return;
            }
            if (journal == null) {
                var dir = EditJournal.directory(p);
                saving =
                        CompletableFuture.supplyAsync(() -> EditJournal.save(dir, id, plan, pages));
                return;
            }
            if (written < pages.size()) {
                var page = pages.get(written);
                if (!loaded(p, page.before().keySet().iterator().next())) return;
                BatchEdits.validatePart(p, page, true);
                if (!page.after().isEmpty())
                    EditJournal.mark(journal, applied.size() + page.after().size());
                page.after()
                        .forEach(
                                (pos, state) ->
                                        applied.push(
                                                new EditJournal.Change(
                                                        pos,
                                                        page.before().get(pos).state(),
                                                        state)));
                if (!page.after().isEmpty()) BatchEdits.publish(level, page.after());
                for (var pos : page.before().keySet()) {
                    var now = BatchEdits.read(p, pos);
                    if (!now.state()
                            .equals(page.after().getOrDefault(pos, page.before().get(pos).state())))
                        throw new Conflict(pos);
                    observed.put(pos, now);
                }
                written++;
                if (written == pages.size() || section(page) != section(pages.get(written)))
                    completed++;
                return;
            }
            while (verified < pages.size()) {
                var page = pages.get(verified);
                if (!loaded(p, page.before().keySet().iterator().next())) return;
                for (var pos : page.before().keySet())
                    if (!observed.get(pos).matchesReload(BatchEdits.read(p, pos)))
                        throw new Conflict(pos);
                verified++;
                if (System.nanoTime() >= stop) return;
            }
            var entry =
                    new EditHistory.Transaction(
                            id,
                            new EditSnapshot(plan.dimension(), plan.actor(), plan.before()),
                            new EditSnapshot(plan.dimension(), plan.actor(), observed),
                            plan.after().keySet(),
                            group);
            clear();
            commit.accept(entry);
            done = true;
        }

        private boolean loaded(ServerPlayer player, BlockPos pos) {
            if (!ServerConfig.remote(player) && !player.serverLevel().hasChunkAt(pos)) {
                paused = true;
                return false;
            }
            waiting = !window.acquire(player, pos);
            return !waiting;
        }

        private void clear() {
            if (journal != null)
                try {
                    Files.deleteIfExists(journal);
                    Files.deleteIfExists(EditJournal.cursor(journal));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
        }
    }

    private static final int MAX_TARGETS = BatchEdits.MAX_TARGETS;
}
