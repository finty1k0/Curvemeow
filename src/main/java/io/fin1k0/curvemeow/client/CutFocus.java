package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.RegionPicker;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.*;

import java.util.*;

/** Chisel hover is transient. Only a proposal actually drawn under the crosshair may be sent. */
final class CutFocus {
    private final Editor editor;
    private final EditSession session;
    private List<Face> faces = List.of();
    private boolean across;
    private Wire.Target target;
    private List<Preview> options = List.of();
    private final List<RegionPicker.Part> parts = new ArrayList<>();
    private int nearest = -1, selected = -1;
    private RuntimeException error;
    private Preview shown;

    CutFocus(Editor editor) {
        this.editor = editor;
        this.session = editor.session;
    }

    boolean held() {
        return session.mc.player != null
                && ToolKind.of(session.mc.player.getMainHandItem()) == ToolKind.CUT;
    }

    Preview shown() {
        return shown;
    }

    boolean manual() {
        return selected != nearest;
    }

    void clear() {
        target = null;
        faces = List.of();
        options = List.of();
        parts.clear();
        nearest = selected = -1;
        error = null;
        shown = null;
    }

    private void prepare() {
        var draft = session.draft;
        var next = new ArrayList<>(draft.faces);
        if (draft.active != null) next.add(draft.active);
        if (target == session.original && across == draft.multi() && faces.equals(next)) return;
        clear();
        target = session.original;
        faces = List.copyOf(next);
        across = draft.multi();
        try {
            options = editor.previews.cuts(faces);
            for (int i = 0; i < options.size(); i++)
                for (var item : options.get(i).meshes().entrySet())
                    parts.add(new RegionPicker.Part(i, Cells.v(item.getKey()), item.getValue()));
        } catch (IllegalArgumentException ex) {
            // A partially constructed patch may not close yet. Report it only on use.
            error = ex;
        }
    }

    private int pick(Camera camera) {
        V eye = Cells.v(camera.getPosition());
        double length = 12;
        // A different foreground block or entity occludes this edit.
        var hit = session.mc.hitResult;
        if (hit != null
                && hit.getType() != HitResult.Type.MISS
                && !(hit instanceof BlockHitResult b
                        && options.get(0).meshes().containsKey(b.getBlockPos())))
            length = Math.min(length, eye.minus(Cells.v(hit.getLocation())).len());
        return RegionPicker.nearest(parts, eye, editor.vec(camera.getLookVector()).mul(length));
    }

    private Preview update(Camera camera) {
        var draft = session.draft;
        if (session.target == null
                || !held()
                || session.mc.screen != null
                || session.pending != null
                || draft.active == null && (draft.faces.isEmpty() || !draft.points.isEmpty())) {
            clear();
            return null;
        }
        prepare();
        if (error != null) return null;
        int hit = pick(camera);
        if (hit != nearest) selected = nearest = hit;
        return selected < 0 ? null : options.get(selected);
    }

    Preview render(Camera camera) {
        if (session.preview != null
                && session.pending == null
                && held()
                && !session.draft.faces.isEmpty()) session.cancelPreview();
        if (session.preview != null) {
            clear();
            return session.preview;
        }
        shown = update(camera);
        return shown;
    }

    void use(boolean cycle) {
        if (session.pending != null) throw new Problem("hud.wait");
        var draft = session.draft;
        if (draft.active == null && !draft.points.isEmpty()) throw new Problem("draft.finish");
        if (session.target == null || draft.active == null && draft.faces.isEmpty())
            throw new Problem("tool.draw");
        var displayed = shown;
        var proposal = update(session.mc.gameRenderer.getMainCamera());
        if (error != null) throw error;
        if (proposal == null || proposal != displayed) throw new Problem("tool.aim_cut");
        if (cycle) {
            selected = (selected + 1) % options.size();
            return;
        }
        session.preview = proposal;
        editor.send(false);
    }
}
