package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.tr;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.geometry.V;
import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.sync.Action;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

/** Interpret a single main-hand click. Selection belongs to the session, not a hotbar slot. */
final class ToolActions {
    private static final Editor editor = Editor.INSTANCE;
    private static final EditSession session = editor.session;

    static void use(ToolKind tool, boolean shift) {
        if (session.pending != null) throw new Problem("hud.wait");
        switch (tool) {
            case SELECT -> select();
            case GRID -> {
                session.draft.changeGrid(shift ? -1 : 1);
                editor.say(tr("panel.grid", session.draft.grid));
            }
            case TRIANGLE, QUAD -> draw(tool == ToolKind.TRIANGLE ? 3 : 4);
            case ERASE -> erase(shift);
            case CUT, ADD -> region(tool == ToolKind.CUT ? Draft.Mode.CUT : Draft.Mode.ADD, shift);
            case RESTORE -> {
                var pos = aimed();
                if (Cells.get(session.mc.level, pos) == null) throw new Problem("tool.original");
                editor.direct(pos, Action.RESET, "");
            }
            case TEMPLATE -> throw new Problem("tool.blank");
        }
    }

    private static BlockPos hit() {
        return session.mc.hitResult instanceof BlockHitResult b
                        && b.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos()
                : null;
    }

    private static BlockPos aimed() {
        var pos = hit();
        if (pos == null || !Cells.allowed(session.mc.level.getBlockState(pos).getBlock()))
            throw new Problem("draft.aim");
        return pos;
    }

    private static void select() {
        var pos = hit();
        if (session.target != null && (pos == null || session.target.equals(pos))) {
            session.stop();
            editor.say(tr("tool.exited"));
            return;
        }
        if (session.hasWork()) throw new Problem("tool.unfinished");
        pos = aimed();
        session.reset();
        session.select(pos);
        editor.say(tr("tool.selected", pos.toShortString()));
    }

    private static void draw(int corners) {
        if (session.preview != null) throw new Problem("tool.back");
        if (session.target == null) session.select(aimed());
        Draft draft = session.draft;
        if (draft.corners != corners && !draft.points.isEmpty()) throw new Problem("draft.finish");
        draft.corners = corners;
        editor.tick();
        editor.right();
    }

    private static void erase(boolean last) {
        if (session.target == null) throw new Problem("tool.no_face");
        var camera = session.mc.gameRenderer.getMainCamera();
        V origin = Cells.v(camera.getPosition()).minus(Cells.v(session.target));
        session.draft.erase(origin, editor.vec(camera.getLookVector()).mul(32), last);
        session.cancelPreview();
        editor.say(tr("tool.erased"));
    }

    private static void region(Draft.Mode mode, boolean cycle) {
        Draft draft = session.draft;
        if (session.target == null) throw new Problem("tool.draw");
        if (draft.active != null) draft.select();
        if (!draft.points.isEmpty()) throw new Problem("draft.finish");
        if (draft.faces.isEmpty()) throw new Problem("tool.draw");
        if (draft.mode != mode) {
            session.cancelPreview();
            draft.mode = mode;
        }
        if (session.preview != null && !cycle) editor.send(false);
        else editor.previews.cycle();
    }
}
