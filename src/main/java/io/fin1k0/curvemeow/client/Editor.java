package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.*;

import org.joml.Vector3f;

import java.util.*;

/** Coordinates the local player's editing commands and world interaction. */
final class Editor {
    static final Editor INSTANCE = new Editor();
    final EditSession session = new EditSession();
    final PreviewBuilder previews = new PreviewBuilder(session);
    final RegionFocus focus = new RegionFocus(this);

    void say(String message) {
        if (session.mc.player != null)
            session.mc.player.displayClientMessage(
                    Component.literal("CurveMeow · " + message), true);
    }

    void attempt(Runnable fn) {
        try {
            fn.run();
        } catch (RuntimeException e) {
            say(Messages.failure(e).getString());
        }
    }

    void tick() {
        if (!session.enabled) return;
        if (session.mc.player == null
                || !session.mc.player.isCreative()
                || session.editingLevel != null && session.editingLevel != session.mc.level) {
            session.stop();
            return;
        }
        session.editingLevel = session.mc.level;
        if (session.mc.screen != null || session.preview != null) return;
        session.hover = null;
        if (session.mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = hit.getBlockPos();
            if (Cells.allowed(session.mc.level.getBlockState(p).getBlock())) session.hover = p;
            if (session.firstCorner != null
                    || session.draft.locked()
                    || session.draft.node >= 0
                    || session.draft.active != null) return;
            if (session.hover != null
                    && (session.target == null
                            || session.draft.multi()
                            || session.volume != null && session.volume.box.contains(p)
                            || session.target.equals(p))) {
                V origin = Cells.v(p),
                        eye =
                                Cells.v(session.mc.gameRenderer.getMainCamera().getPosition())
                                        .minus(origin);
                V point = Cells.v(hit.getLocation()).minus(origin);
                double radius = 16 * point.minus(eye).len() / session.mc.getWindow().getHeight();
                V snap =
                        Draft.snap(
                                point,
                                eye,
                                session.draft.grid,
                                WorldQueries.current(session.mc.level, p).shape().mesh(),
                                session.draft.project,
                                radius);
                session.draft.cursor =
                        snap == null
                                ? null
                                : snap.plus(origin)
                                        .minus(
                                                Cells.v(
                                                        session.target == null
                                                                ? p
                                                                : session.target));
                return;
            }
        }
        if (!session.draft.locked() && session.draft.node < 0 && session.draft.active == null)
            session.draft.cursor = session.volume == null ? null : boxCursor();
    }

    // After a cut an entire cell can be air. Its outer corners are still usable for filling.
    private V boxCursor() {
        var camera = session.mc.gameRenderer.getMainCamera();
        Vec3 start = camera.getPosition(),
                end = start.add(Cells.mc(vec(camera.getLookVector()).mul(12)));
        var box = session.volume.box;
        var hit =
                new AABB(
                                Vec3.atLowerCornerOf(box.min()),
                                Vec3.atLowerCornerOf(box.max().offset(1, 1, 1)))
                        .clip(start, end);
        if (hit.isEmpty()
                || session.mc.hitResult != null
                        && session.mc.hitResult.getType() != HitResult.Type.MISS
                        && start.distanceToSqr(session.mc.hitResult.getLocation()) + 1e-6
                                < start.distanceToSqr(hit.get())) return null;
        V p = Cells.v(hit.get()).minus(Cells.v(box.min()));
        int g = session.draft.grid;
        return p.mul(g).plus(V.ONE.mul(.5)).floor().mul(1.0 / g).max(V.ZERO).min(box.size());
    }

    V vec(Vector3f v) {
        return new V(v.x(), v.y(), v.z());
    }

    void move(int axis, int sign) {
        session.lock();
        var cam = session.mc.gameRenderer.getMainCamera();
        session.draft.move(
                axis,
                sign,
                Draft.directions(
                        vec(cam.getLeftVector()).mul(-1),
                        vec(cam.getUpVector()),
                        vec(cam.getLookVector())));
    }

    void right() {
        if (session.preview != null || session.pending != null) return;
        session.lock();
        session.draft.select();
        if (session.draft.active == null && session.draft.points.isEmpty()) say(tr("draft.added"));
    }

    void reopen() {
        var form = session.current().shape();
        if (form.parts().isEmpty()) throw new Problem("draft.no_face");
        Form.Part part = form.parts().get(0);
        BlockPos at = session.target;
        if (part.delta() == null) {
            if (form.mesh().solid()) throw new Problem("draft.recipe");
            session.reset();
            session.hover = at;
            session.lock();
            session.draft.mode = Draft.Mode.SHEET;
            session.draft.across = false;
            session.draft.reopen(part.face());
            return;
        }
        if (form.mesh().solid()) throw new Problem("draft.recipe");
        BlockPos anchor = at.subtract(WorldQueries.pos(part.delta()));
        Map<V, Form> group = new LinkedHashMap<>();
        Map<BlockPos, Form> collected = new LinkedHashMap<>();
        for (V delta : Fragments.split(part.face()).keySet()) {
            BlockPos p = anchor.offset(WorldQueries.pos(delta));
            Form f = WorldQueries.current(session.mc.level, p).shape();
            if (f.parts().isEmpty()) throw new Problem("draft.missing", p.toShortString());
            group.put(delta, f);
            collected.put(p, f);
        }
        Face source = Fragments.join(group);
        session.reset();
        session.hover = at;
        session.lock();
        session.old = collected;
        session.draft.mode = Draft.Mode.SHEET;
        session.draft.across = true;
        session.draft.reopen(source.map(v -> v.minus(part.delta())));
    }

    void direct(BlockPos target, Action action, String payload) {
        if (session.hasWork()) throw new Problem("tool.unfinished");
        direct(Wire.Target.at(session.mc.level, target), action, payload);
    }

    void direct(Wire.Target target, Action action, String payload) {
        if (session.pending != null) throw new Problem("hud.wait");
        session.enabled = true;
        session.editingLevel = session.mc.level;
        var id = UUID.randomUUID();
        Wire.send(
                new Wire.Request(
                        id, WorldQueries.dim(session.mc.level), action, List.of(target), payload));
        session.saving = action == Action.SAVE_TEMPLATE;
        session.pending = id;
    }

    void undo() {
        if (session.pending != null) return;
        if (session.draft.undoAddition()) {
            session.cancelPreview();
            focus.clear();
            say(tr("draft.undo"));
        } else if (session.preview != null) session.cancelPreview();
        else send(true);
    }

    void send(boolean undo) {
        if (session.pending != null) return;
        if (!undo && session.preview == null) throw new Problem("draft.select");
        UUID id = UUID.randomUUID();
        String dimension = WorldQueries.dim(session.mc.level);
        if (session.volume != null) {
            if (!session.volume.current(session.mc.level)) throw new Problem("edit.volume_stale");
            if (undo) {
                Wire.send(
                        new Wire.Request(
                                id, dimension, Action.VOLUME_UNDO, session.volume.versions, ""));
                session.pending = id;
                return;
            }
        }
        Wire.send(
                undo
                        ? new Wire.Request(id, dimension, Action.UNDO, List.of(), "")
                        : session.preview.request(id, dimension));
        session.pending = id;
    }
}
