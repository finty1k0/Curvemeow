package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.CellVersion;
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
    private boolean enabled, pinned, saving;
    private BlockPos target, hover, firstCorner;
    private CellVersion original;
    private UUID pending;
    private net.minecraft.client.multiplayer.ClientLevel editingLevel;
    private Preview preview;
    private VolumeDraft volume;
    private int cycleIndex = -1;

    boolean enabled() {
        return enabled;
    }

    boolean pinned() {
        return pinned;
    }

    BlockPos target() {
        return target;
    }

    BlockPos hover() {
        return hover;
    }

    BlockPos firstCorner() {
        return firstCorner;
    }

    CellVersion original() {
        return original;
    }

    UUID pending() {
        return pending;
    }

    Preview preview() {
        return preview;
    }

    VolumeDraft volume() {
        return volume;
    }

    void hover(BlockPos pos) {
        hover = pos;
    }

    boolean ready() {
        if (!enabled) return false;
        if (mc.player == null || !mc.player.isCreative() || editingLevel != mc.level) {
            stop();
            return false;
        }
        return mc.screen == null && preview == null && pending == null;
    }

    void submit(Wire.Request request) {
        if (pending != null) throw new Problem("hud.wait");
        Wire.send(request);
        enabled = true;
        editingLevel = mc.level;
        saving = request.action() == Action.SAVE_TEMPLATE;
        pending = request.id();
    }

    void propose(Preview next) {
        if (pending != null) throw new Problem("hud.wait");
        preview = Objects.requireNonNull(next);
        cycleIndex = -1;
    }

    void cycle(List<Preview> choices) {
        int index = (cycleIndex + 1) % choices.size();
        propose(choices.get(index));
        cycleIndex = index;
    }

    void reset() {
        draft.clear();
        volume = null;
        draft.setExtent(V.ONE);
        firstCorner = null;
        target = null;
        pinned = false;
        original = null;
        cancelPreview();
        draft.aim(null);
    }

    void cancelPreview() {
        preview = null;
        cycleIndex = -1;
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
            draft.setGrid(ClientConfig.GRID_RESOLUTION.get());
            enabled = true;
            editingLevel = mc.level;
            target = hover;
            original = CellVersion.at(mc.level, target);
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
            original = CellVersion.at(mc.level, target);
            cancelPreview();
        }
    }

    boolean hasWork() {
        return preview != null
                || draft.active() != null
                || !draft.points().isEmpty()
                || !draft.faces().isEmpty();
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
        draft.setGrid(ClientConfig.GRID_RESOLUTION.get());
        hover = pos;
        target = pos;
        original = CellVersion.at(mc.level, pos);
        pinned = true;
    }

    void selectVolume(VolumeDraft next) {
        reset();
        select(next.box.min());
        volume = next;
        draft.setExtent(volume.box.size());
    }
}
