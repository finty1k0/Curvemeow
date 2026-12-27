package io.finty.curvemeow.client;

import static io.finty.curvemeow.client.Labels.*;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.forge.Messages;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Coordinates the local player's editing commands and world interaction. */
final class Editor {
    static final Editor INSTANCE = new Editor();
    final EditSession session = new EditSession();
    final PreviewBuilder previews = new PreviewBuilder(session);
    final RegionFocus focus = new RegionFocus(session, previews);

    void say(String message) {
        if (session.mc.player != null)
            session.mc.player.displayClientMessage(
                    Component.literal("Curvemeow · " + message), true);
    }

    void attempt(Runnable fn) {
        try {
            fn.run();
        } catch (RuntimeException e) {
            say(Messages.failure(e).getString());
        }
    }

    void tick() {
        if (session.volume() != null
                && session.mc.level != null
                && session.pending() == null
                && session.volume().tick(session.mc.level)) {
            session.cancelPreview();
            focus.clear();
        }
        if (session.ready()) {
            if (session.path != null) {
                attempt(session.path::tick);
                return;
            }
            if (session.paint != null) DecalTool.aim(session);
            else CursorTargeting.update(session);
        }
    }

    void escape() {
        if (session.draft.locked() || session.draft.node() >= 0) session.draft.unlock();
        else if (session.preview() != null) session.cancelPreview();
        else if (session.target() != null) session.reset();
        else stop();
    }

    void back() {
        if (session.preview() != null) session.cancelPreview();
        else session.draft.back();
    }

    void stop() {
        focus.clear();
        session.stop();
    }

    void right() {
        if (session.preview() != null || session.pending() != null) return;
        session.lock();
        session.draft.select();
        if (session.draft.active() == null && session.draft.points().isEmpty())
            say(tr("draft.added"));
    }

    void direct(BlockPos target, Action action, String payload) {
        if (session.hasWork()) throw new Problem("tool.unfinished");
        direct(CellVersion.at(session.mc.level, target), action, payload);
    }

    void direct(CellVersion target, Action action, String payload) {
        if (session.pending() != null) throw new Problem("hud.wait");
        session.submit(
                new Wire.Request(
                        UUID.randomUUID(),
                        WorldQueries.dim(session.mc.level),
                        action,
                        List.of(target),
                        payload));
    }

    void useRegion(boolean cycle) {
        if (focus.use(cycle)) send(false);
    }

    void undo() {
        if (session.pending() != null) return;
        if (session.draft.undoAddition()) {
            session.cancelPreview();
            focus.clear();
            say(tr("draft.undo"));
        } else if (session.preview() != null) session.cancelPreview();
        else send(true);
    }

    void send(boolean undo) {
        if (session.pending() != null) return;
        if (!undo && session.preview() == null) throw new Problem("draft.select");
        UUID id = UUID.randomUUID();
        String dimension = WorldQueries.dim(session.mc.level);
        if (session.volume() != null) {
            if (!session.volume().current(session.mc.level)) throw new Problem("edit.volume_stale");
            if (undo) {
                if (session.volume().waiting()) throw new Problem("hud.wait");
                session.submit(
                        new Wire.Request(
                                id,
                                dimension,
                                Action.VOLUME_UNDO,
                                session.volume().targets(session.mc.level),
                                io.finty.curvemeow.sync.PathCodec.wrap(
                                        session.volume().box.path(),
                                        session.volume().incremental() ? "r:" : "")));
                return;
            }
        }
        session.submit(
                undo
                        ? new Wire.Request(id, dimension, Action.UNDO, List.of(), "")
                        : session.preview().request(id, dimension));
    }
}
