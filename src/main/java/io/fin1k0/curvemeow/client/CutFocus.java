package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.RegionPicker;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraft.client.Camera;
import net.minecraft.world.level.ClipContext;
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

    boolean throughSurface() {
        // A closed internal cavity has no visible exterior face to tint.
        return manual() || options.size() == 1;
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
        Vec3 start = camera.getPosition();
        V eye = Cells.v(start);
        V ray = editor.vec(camera.getLookVector()).mul(12);
        // Vanilla picking stops at the player's normal reach. Trace the entire edit ray
        // from the same camera used for the overlay, including in third person.
        var block =
                session.mc.level.clip(
                        new ClipContext(
                                start,
                                start.add(Cells.mc(ray)),
                                ClipContext.Block.OUTLINE,
                                ClipContext.Fluid.NONE,
                                session.mc.player));
        if (block.getType() != HitResult.Type.BLOCK
                || (session.volume != null
                        ? !session.volume.box.contains(block.getBlockPos())
                        : !options.get(0).meshes().containsKey(block.getBlockPos()))) return -1;
        if (session.mc.hitResult instanceof EntityHitResult entity
                && start.distanceToSqr(entity.getLocation())
                        < start.distanceToSqr(block.getLocation())) return -1;
        return RegionPicker.nearest(parts, eye, ray);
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
        if (session.volume != null && !session.volume.current(session.mc.level)) {
            clear();
            error = new Problem("edit.volume_stale");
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
