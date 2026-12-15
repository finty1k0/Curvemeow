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

/** Tool hover is transient. Only a proposal actually drawn under the crosshair may be sent. */
final class RegionFocus {
    private final PreviewBuilder previews;
    private final EditSession session;
    private List<Face> faces = List.of();
    private boolean adding;
    private Wire.Target target;
    private List<Preview> options = List.of();
    private final List<RegionPicker.Part> parts = new ArrayList<>();
    private int nearest = -1, selected = -1;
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
        return selected != nearest;
    }

    boolean throughSurface() {
        // A closed internal cavity has no visible exterior face to tint.
        return manual() || !adding && options.size() == 1;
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
            options = previews.regions(faces, add);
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
        V ray =
                new V(
                                camera.getLookVector().x(),
                                camera.getLookVector().y(),
                                camera.getLookVector().z())
                        .mul(12);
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
        boolean blocked = block.getType() == HitResult.Type.BLOCK;
        if (!adding
                && (!blocked
                        || (session.volume() != null
                                ? !session.volume().box.contains(block.getBlockPos())
                                : !options.get(0).meshes().containsKey(block.getBlockPos()))))
            return -1;
        // A proposed addition can be entirely in air, before the first world hit.
        double reach = ray.len();
        if (adding && blocked)
            reach = Math.min(reach, start.distanceTo(block.getLocation()) + 1e-6);
        if (session.mc.hitResult instanceof EntityHitResult entity) {
            double d = start.distanceTo(entity.getLocation());
            if (!adding && d < start.distanceTo(block.getLocation())) return -1;
            reach = Math.min(reach, d);
        }
        return RegionPicker.nearest(parts, eye, ray.mul(reach / ray.len()));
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
        // Preserve the original two-click workflow for a lone fill.
        int hit = adding && options.size() == 1 ? 0 : pick(camera);
        if (hit != nearest) selected = nearest = hit;
        return selected < 0 ? null : options.get(selected);
    }

    Preview render(Camera camera) {
        if (session.pending() != null
                || !held()
                || session.draft.faces().isEmpty() && session.draft.active() == null) {
            if (session.pending() == null
                    && session.preview() == shown
                    && adding
                    && options.size() > 1) session.cancelPreview();
            clear();
            return session.preview();
        }
        var hovered = update(camera);
        if (session.preview() != null && session.preview() != hovered) session.cancelPreview();
        if (adding && options.size() == 1) {
            shown = null;
            return session.preview();
        }
        shown = hovered;
        return shown;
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
        if (proposal == null || proposal != displayed && (!adding || options.size() > 1))
            throw new Problem(adding ? "tool.aim_add" : "tool.aim_cut");
        draft.setAdding(adding);
        if (adding && draft.active() != null) draft.select();
        if (cycle && options.size() > 1) {
            session.cancelPreview();
            selected = (selected + 1) % options.size();
            return false;
        }
        if (adding && (session.preview() != proposal || cycle)) {
            session.propose(proposal);
            return false;
        }
        session.propose(proposal);
        return true;
    }
}
