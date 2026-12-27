package io.finty.curvemeow.client;

import static org.lwjgl.glfw.GLFW.*;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.item.ToolKind;
import io.finty.curvemeow.sync.PathCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

import java.util.*;
import java.util.concurrent.*;

final class PathDraft {
    private static final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    r -> {
                        var thread = new Thread(r, "Curvemeow path selection");
                        thread.setDaemon(true);
                        return thread;
                    });
    final PathSelection.Profile profile;
    private final List<BlockPos> points = new ArrayList<>();
    private int index = -1;
    private Future<Selection> task;
    private Selection confirmed;
    private final EditSession session;

    PathDraft(EditSession session, PathSelection.Profile profile, List<BlockPos> vertices) {
        this.session = session;
        this.profile = profile;
        points.addAll(vertices);
        index = points.size() - 1;
    }

    record View(
            PathSelection.Profile profile,
            List<BlockPos> points,
            int selected,
            BlockPos hover,
            boolean waiting,
            Selection confirmed) {}

    static View current(EditSession s) {
        if (s.path != null) return s.path.view();
        if (s.volume() == null || s.volume().box.path() == null) return null;
        var box = s.volume().box;
        return new View(box.path().profile(), box.path().points(), -1, null, false, box);
    }

    View view() {
        return new View(
                profile,
                List.copyOf(points),
                index,
                confirmed == null ? hit() : null,
                task != null,
                confirmed);
    }

    static boolean held(EditSession session) {
        var p = session.mc.player;
        return p != null && p.isCreative() && ToolKind.of(p.getMainHandItem()) == ToolKind.SELECT;
    }

    static void configure(EditSession s) {
        if (s.pending() != null || s.hasWork() || s.path != null && s.path.task != null)
            throw new Problem("tool.unfinished");
        s.mc.setScreen(new PathScreen(s));
    }

    private BlockPos hit() {
        return session.mc.hitResult instanceof BlockHitResult b
                        && b.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos()
                : null;
    }

    void click(boolean move) {
        if (confirmed != null) {
            session.stop();
            return;
        }
        var p = hit();
        if (p == null) throw new Problem("draft.aim");
        pick(p, move);
    }

    void pick(BlockPos pos, boolean move) {
        if (task != null) throw new Problem("hud.wait");
        var p = pos.immutable();
        int i = move && index >= 0 ? index : points.size();
        if (i > 0 && points.get(i - 1).equals(p)
                || i + 1 < points.size() && points.get(i + 1).equals(p))
            throw new Problem("path.duplicate");
        if (i < points.size()) points.set(i, p);
        else {
            if (i >= PathCodec.MAX_POINTS) throw new Problem("edit.limit");
            points.add(p);
        }
        index = i;
    }

    boolean key(int key, int mods) {
        if (key == GLFW_KEY_ESCAPE) {
            session.stop();
            return true;
        }
        if (task != null || confirmed != null) return false;
        if (key == GLFW_KEY_N) {
            if (index >= 0)
                index =
                        Math.floorMod(
                                index + ((mods & GLFW_MOD_SHIFT) == 0 ? 1 : -1), points.size());
        } else if (key == GLFW_KEY_BACKSPACE
                || key == GLFW_KEY_Z && (mods & GLFW_MOD_CONTROL) != 0) {
            if (index >= 0) {
                int i = key == GLFW_KEY_Z ? points.size() - 1 : index;
                points.remove(i);
                if (i > 0 && i < points.size() && points.get(i).equals(points.get(i - 1)))
                    points.remove(i);
                index = Math.min(i, points.size() - 1);
            }
        } else if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
            var path = new PathSelection(points, profile);
            task = worker.submit(() -> Selection.path(path));
        } else return false;
        return true;
    }

    void close() {
        if (task != null) task.cancel(true);
    }

    void tick() {
        if (task == null || !task.isDone()) return;
        var ready = task;
        task = null;
        try {
            confirmed = ready.get();
            session.selectVolume(new VolumeDraft(confirmed, session.mc.level));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException problem) throw problem;
            throw new Problem("path.invalid");
        }
    }
}
