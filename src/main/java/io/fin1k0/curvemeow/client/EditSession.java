package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.ClientConfig;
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
    boolean enabled, pinned, saving;
    BlockPos target, hover;
    // A first corner is not yet an editable target.
    BlockPos firstCorner;
    Wire.Target original;
    List<Surgery.Choice> choices = List.of();
    int selected = -1;
    UUID pending;
    net.minecraft.client.multiplayer.ClientLevel editingLevel;
    Map<BlockPos, Form> old = Map.of();
    Preview preview;
    VolumeDraft volume;

    void reset() {
        draft.clear();
        volume = null;
        draft.extent = V.ONE;
        firstCorner = null;
        target = null;
        pinned = false;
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
        saving = false;
        pending = null;
        editingLevel = null;
    }

    BlockPos lock() {
        if (target == null) {
            if (hover == null) throw new Problem("draft.aim");
            draft.grid = ClientConfig.GRID_RESOLUTION.get();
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
        if (saving) {
            saving = false;
            return;
        }
        if (r.accepted()) {
            if (volume != null && mc.level != null) {
                selectVolume(new VolumeDraft(volume.first, volume.second, mc.level));
                return;
            }
            BlockPos keep = pinned ? target : null;
            reset();
            if (keep != null && mc.level != null) select(keep);
        } else if (target != null && r.status() == Wire.Status.CONFLICT) {
            original = Wire.Target.at(mc.level, target);
            cancelPreview();
        }
    }

    boolean hasWork() {
        return preview != null
                || draft.active != null
                || !draft.points.isEmpty()
                || !draft.faces.isEmpty();
    }

    void beginBox(BlockPos pos) {
        reset();
        enabled = true;
        editingLevel = mc.level;
        firstCorner = pos.immutable();
        hover = firstCorner;
    }

    void select(BlockPos pos) {
        firstCorner = null;
        enabled = true;
        editingLevel = mc.level;
        draft.grid = ClientConfig.GRID_RESOLUTION.get();
        hover = pos;
        target = pos;
        original = Wire.Target.at(mc.level, pos);
        pinned = true;
    }

    void selectVolume(VolumeDraft next) {
        reset();
        select(next.box.min());
        volume = next;
        draft.extent = volume.box.size();
        draft.across = false;
        draft.mode = Draft.Mode.CUT;
    }

    void toggleAcross() {
        if (hasWork()) throw new Problem("panel.empty");
        draft.across = !draft.across;
        if (draft.across) draft.curved = true;
    }
}
