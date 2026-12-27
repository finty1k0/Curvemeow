package io.finty.curvemeow.client;

import static io.finty.curvemeow.client.Labels.tr;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.forge.Materials;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.item.TemplateData;
import io.finty.curvemeow.item.ToolKind;
import io.finty.curvemeow.sync.Action;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

/** Interpret a single main-hand click. Selection belongs to the session, not a hotbar slot. */
final class ToolActions {
    private final Editor editor;
    private final EditSession session;

    ToolActions(Editor editor) {
        this.editor = editor;
        session = editor.session;
    }

    void use(ToolKind tool, boolean shift) {
        if (session.pending() != null) throw new Problem("hud.wait");
        if (session.path != null) {
            if (tool != ToolKind.SELECT) throw new Problem("path.finish");
            session.path.click(shift);
            return;
        }
        if (session.firstCorner() != null && tool != ToolKind.SELECT)
            throw new Problem("hud.first_corner");
        if (session.paint != null) {
            DecalTool.click(session);
            return;
        }
        switch (tool) {
            case SELECT -> select(shift);
            case TRIANGLE, QUAD -> draw(tool == ToolKind.TRIANGLE ? 3 : 4);
            case ERASE -> erase();
            case CUT, ADD -> editor.useRegion(shift);
            case TEMPLATE -> template(shift);
        }
    }

    private void template(boolean save) {
        if (session.volume() != null) throw new Problem("tool.volume_template");
        var mc = session.mc;
        var stack = mc.player.getMainHandItem();
        var reference = TemplateData.reference(mc.player);
        if (!save && !TemplateData.filled(stack)) throw new Problem("tool.blank");
        BlockPos pos = aimed();
        if (!save) {
            editor.direct(pos, Action.APPLY_TEMPLATE, reference);
            return;
        }
        var source = WorldQueries.current(mc.level, pos);
        int steps = source.history().size();
        if (steps == 0 && source.decals().isEmpty()) throw new Problem("history.empty");
        var target = CellVersion.at(mc.level, pos);
        var level = mc.level;
        mc.setScreen(
                new TemplateNameScreen(
                        stack.copy(),
                        steps,
                        source.decals().size(),
                        name -> {
                            if (mc.level != level
                                    || mc.player == null
                                    || !TemplateData.reference(mc.player).equals(reference))
                                throw new Problem("tool.changed");
                            editor.direct(target, Action.SAVE_TEMPLATE, reference + name);
                        }));
    }

    private BlockPos hit() {
        return session.mc.hitResult instanceof BlockHitResult b
                        && b.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos()
                : null;
    }

    private BlockPos aimed() {
        var pos = hit();
        if (pos == null || !Materials.allowed(session.mc.level.getBlockState(pos).getBlock()))
            throw new Problem("draft.aim");
        return pos;
    }

    private void select(boolean resize) {
        if (session.firstCorner() != null) {
            finishBox(session.firstCorner(), aimed());
            return;
        }
        var pos = hit();
        if (session.target() != null) {
            if (session.volume() != null && session.volume().box.path() != null) {
                if (resize) {
                    PathDraft.configure(session);
                    return;
                }
                if (session.hasWork()) throw new Problem("tool.unfinished");
                editor.stop();
                editor.say(tr("tool.exited"));
                return;
            }
            if (resize && pos != null) {
                if (session.hasWork()) throw new Problem("tool.unfinished");
                finishBox(
                        session.volume() == null ? session.target() : session.volume().first,
                        aimed());
                return;
            }
            if (pos == null
                    || session.target().equals(pos)
                    || session.volume() != null && session.volume().box.contains(pos)) {
                editor.stop();
                editor.say(tr("tool.exited"));
                return;
            }
        }
        if (session.hasWork()) throw new Problem("tool.unfinished");
        session.beginBox(aimed());
        editor.say(tr("hud.corner_position", session.firstCorner().toShortString()));
    }

    private void finishBox(BlockPos first, BlockPos second) {
        if (first.equals(second)) {
            session.reset();
            session.select(first);
            editor.say(tr("tool.selected", first.toShortString()));
            return;
        }
        var next = new VolumeDraft(first, second, session.mc.level);
        var box = next.box;
        session.selectVolume(next);
        editor.say(tr("tool.volume", box.min().toShortString(), box.max().toShortString()));
    }

    private void draw(int corners) {
        if (session.preview() != null) throw new Problem("tool.back");
        if (session.target() == null) session.select(aimed());
        Draft draft = session.draft;
        draft.pen(corners);
        editor.tick();
        editor.right();
    }

    private void erase() {
        if (session.target() == null) throw new Problem("tool.no_face");
        var camera = session.mc.gameRenderer.getMainCamera();
        V origin = Coordinates.v(camera.getPosition()).minus(Coordinates.v(session.target()));
        session.draft.erase(origin, Coordinates.v(camera.getLookVector()).mul(32));
        session.cancelPreview();
        editor.say(tr("tool.erased"));
    }
}
