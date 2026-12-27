package io.finty.curvemeow.client;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.item.ToolKind;

import net.minecraft.client.Camera;

import java.util.*;

/** Tool hover is transient. Only a proposal actually drawn under the crosshair may be sent. */
final class RegionFocus {
    private final PreviewBuilder previews;
    private final EditSession session;
    private List<Face> faces = List.of();
    private boolean adding;
    private CellVersion target;
    private RegionCandidates candidates;
    private RuntimeException error;
    private Preview shown;

    RegionFocus(EditSession session, PreviewBuilder previews) {
        this.session = session;
        this.previews = previews;
    }

    private ToolKind tool() {
        return session.mc.player == null ? null : ToolKind.of(session.mc.player.getMainHandItem());
    }

    boolean held() {
        var tool = tool();
        return tool == ToolKind.CUT || tool == ToolKind.ADD;
    }

    Preview shown() {
        return shown;
    }

    boolean manual() {
        return candidates != null && candidates.manual();
    }

    boolean throughSurface() {
        // A closed internal cavity has no visible exterior face to tint.
        return manual() || !adding && candidates != null && !candidates.multiple();
    }

    void clear() {
        target = null;
        faces = List.of();
        candidates = null;
        error = null;
        shown = null;
    }

    private void prepare(boolean add) {
        var draft = session.draft;
        var next = new ArrayList<>(draft.faces());
        if (draft.active() != null) next.add(draft.active());
        if (adding == add && target == session.original() && faces.equals(next)) return;
        clear();
        adding = add;
        target = session.original();
        faces = List.copyOf(next);
        try {
            candidates = new RegionCandidates(previews.regions(faces, add), add);
        } catch (IllegalArgumentException ex) {
            // A partially constructed patch may not close yet. Report it only on use.
            error = ex;
            if (ex instanceof Problem p
                    && (p.key().equals("hud.wait") || p.key().equals("edit.missing")))
                target = null;
        }
    }

    private Preview update(Camera camera) {
        var draft = session.draft;
        if (session.target() == null
                || !held()
                || session.mc.screen != null
                || session.pending() != null
                || draft.active() == null
                        && (draft.faces().isEmpty() || !draft.points().isEmpty())) {
            clear();
            return null;
        }
        if (session.volume() != null && !session.volume().current(session.mc.level)) {
            clear();
            error = new Problem("edit.volume_stale");
            return null;
        }
        prepare(tool() == ToolKind.ADD);
        if (error != null) return null;
        var volume = session.volume();
        return candidates.hover(session.mc, camera, volume == null ? null : volume.box);
    }

    void updateFrame(Camera camera) {
        if (session.pending() != null
                || !held()
                || session.draft.faces().isEmpty() && session.draft.active() == null) {
            if (session.pending() == null
                    && session.preview() == shown
                    && adding
                    && candidates != null
                    && candidates.multiple()) session.cancelPreview();
            clear();
            return;
        }
        var hovered = update(camera);
        if (session.preview() != null && session.preview() != hovered) session.cancelPreview();
        shown = candidates != null && candidates.loneFill() ? null : hovered;
    }

    boolean use(boolean cycle) {
        if (session.pending() != null) throw new Problem("hud.wait");
        var draft = session.draft;
        if (draft.active() == null && !draft.points().isEmpty()) throw new Problem("draft.finish");
        if (session.target() == null || draft.active() == null && draft.faces().isEmpty())
            throw new Problem("tool.draw");
        var displayed = shown;
        var proposal = update(session.mc.gameRenderer.getMainCamera());
        if (error != null) throw error;
        if (proposal == null || proposal != displayed && !candidates.loneFill())
            throw new Problem(adding ? "tool.aim_add" : "tool.aim_cut");
        draft.setAdding(adding);
        if (adding && draft.active() != null) draft.select();
        if (cycle && candidates.multiple()) {
            session.cancelPreview();
            candidates.cycle();
            return false;
        }
        boolean submit = !adding || session.preview() == proposal && !cycle;
        session.propose(proposal);
        return submit;
    }
}
