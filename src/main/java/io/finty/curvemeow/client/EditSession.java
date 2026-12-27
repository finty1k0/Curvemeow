package io.finty.curvemeow.client;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.forge.ClientConfig;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.*;

/** One local editor session. Draft changes invalidate the previous proposal. */
final class EditSession {
    DecalDraft paint;
    PathDraft path;
    final Draft draft = new Draft();
    final Minecraft mc = Minecraft.getInstance();

    private record Target(CellVersion version, boolean pinned, VolumeDraft volume) {}

    private record Pending(UUID id, boolean saving) {}

    private boolean enabled;
    private BlockPos hover, firstCorner;
    private Target selection;
    private Pending pending;
    private net.minecraft.client.multiplayer.ClientLevel editingLevel;
    private Preview preview;
    private int cycleIndex = -1;

    boolean enabled() {
        return enabled;
    }

    boolean pinned() {
        return selection != null && selection.pinned();
    }

    BlockPos target() {
        return selection == null ? null : selection.version().pos();
    }

    BlockPos hover() {
        return hover;
    }

    BlockPos firstCorner() {
        return firstCorner;
    }

    CellVersion original() {
        return selection == null ? null : selection.version();
    }

    UUID pending() {
        return pending == null ? null : pending.id();
    }

    Preview preview() {
        return preview;
    }

    VolumeDraft volume() {
        return selection == null ? null : selection.volume();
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
        pending = new Pending(request.id(), request.action() == Action.SAVE_TEMPLATE);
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

    void beginPath(PathDraft next) {
        reset();
        enabled = true;
        editingLevel = mc.level;
        path = next;
    }

    void reset() {
        if (path != null) path.close();
        path = null;
        paint = null;
        draft.clear();
        if (volume() != null) volume().close();
        selection = null;
        Tool.select(null, null);
        draft.setExtent(V.ONE);
        firstCorner = null;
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
        pending = null;
        editingLevel = null;
    }

    BlockPos lock() {
        if (selection == null) {
            if (hover == null) throw new Problem("draft.aim");
            draft.setGrid(ClientConfig.GRID_RESOLUTION.get());
            enabled = true;
            editingLevel = mc.level;
            selection = new Target(CellVersion.at(mc.level, hover), false, null);
        }
        return target();
    }

    Design current() {
        return WorldQueries.current(mc.level, lock());
    }

    void reply(Wire.Reply r) {
        if (pending == null || !r.id().equals(pending.id())) return;
        boolean saving = pending.saving();
        pending = null;
        if (saving) return;
        var volume = volume();
        if (r.accepted()) {
            if (volume != null && mc.level != null) {
                selectVolume(new VolumeDraft(volume.first, volume.second, mc.level));
                return;
            }
            BlockPos keep = pinned() ? target() : null;
            reset();
            if (keep != null && mc.level != null) select(keep);
        } else if (selection != null && r.status() == Wire.Status.CONFLICT) {
            paint = null;
            if (volume != null && volume.incremental()) {
                volume.close();
                select(target(), new VolumeDraft(volume.first, volume.second, mc.level));
            } else selection = new Target(CellVersion.at(mc.level, target()), pinned(), volume);
            cancelPreview();
        }
    }

    boolean hasWork() {
        return paint != null
                || preview != null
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
        select(pos, null);
    }

    private void select(BlockPos pos, VolumeDraft volume) {
        firstCorner = null;
        enabled = true;
        editingLevel = mc.level;
        draft.setGrid(ClientConfig.GRID_RESOLUTION.get());
        hover = pos;
        selection =
                new Target(
                        volume != null && !VolumeDraft.present(mc.level, pos)
                                ? new CellVersion(pos, 0, 0, "minecraft:air")
                                : CellVersion.at(mc.level, pos),
                        true,
                        volume);
    }

    void selectVolume(VolumeDraft next) {
        reset();
        select(next.box.min(), next);
        draft.setExtent(next.box.size());
        Tool.select(next.box, WorldQueries.dim(mc.level));
    }
}
