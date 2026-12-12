package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.*;

/** One local editor session. Draft changes invalidate the previous proposal. */
final class EditSession {
    final Draft draft = new Draft();
    final Minecraft mc = Minecraft.getInstance();
    boolean enabled;
    BlockPos target, hover;
    Wire.Target original;
    List<Surgery.Choice> choices = List.of();
    int selected = -1;
    UUID pending;
    net.minecraft.client.multiplayer.ClientLevel editingLevel;
    Map<BlockPos, Form> old = Map.of();
    Preview preview;

    void reset() {
        draft.clear();
        target = null;
        original = null;
        old = Map.of();
        cancelPreview();
        draft.cursor = null;
    }

    void cancelPreview() {
        preview = null;
        choices = List.of();
        selected = -1;
    }

    void stop() {
        reset();
        enabled = false;
        hover = null;
        pending = null;
        editingLevel = null;
    }

    BlockPos lock() {
        if (target == null) {
            if (hover == null) throw new Problem("draft.aim");
            target = hover;
            original = Wire.Target.at(mc.level, target);
        }
        return target;
    }

    Design current() {
        return WorldQueries.current(mc.level, lock());
    }

    void reply(Wire.Reply r) {
        if (!r.id().equals(pending)) return;
        pending = null;
        if (r.accepted()) reset();
        else if (target != null && r.status() == Wire.Status.CONFLICT) {
            original = Wire.Target.at(mc.level, target);
            cancelPreview();
        }
    }

    void mode(Draft.Mode mode) {
        if (draft.mode != mode) {
            reset();
            draft.mode = mode;
        }
    }

    void toggleAcross() {
        if (!draft.points.isEmpty() || !draft.faces.isEmpty()) throw new Problem("panel.empty");
        reset();
        draft.across = !draft.across;
        if (draft.across) draft.curved = true;
    }

    void toggleCorners() {
        if (!draft.points.isEmpty()) throw new Problem("panel.points");
        cancelPreview();
        draft.corners = 7 - draft.corners;
    }
}
