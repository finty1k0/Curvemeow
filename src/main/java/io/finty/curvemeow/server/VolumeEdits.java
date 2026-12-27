package io.finty.curvemeow.server;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.forge.CellVersion;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.BodyPartition;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Surface;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

final class VolumeEdits {
    static Wire.Reply execute(ServerPlayer player, Wire.Request request) {
        var targets = request.targets();
        if (targets.size() < 2) throw new Problem("edit.targets");
        var selection = new Selection(targets.get(0).pos(), targets.get(targets.size() - 1).pos());
        var positions = selection.positions();
        if (!positions.equals(targets.stream().map(CellVersion::pos).toList()))
            throw new Problem("edit.targets");
        var before = new LinkedHashMap<BlockPos, BatchEdits.Snapshot>();
        BlockState fill = null;
        for (var t : targets) {
            var p = t.pos();
            var snap = BatchEdits.expected(player, t);
            if (snap.state().group() != null) throw new Problem("edit.volume_group");
            if (fill == null && !snap.state().block().isAir()) fill = snap.state().block();
            before.put(p, snap);
        }
        var batches = EditHistory.selection(player);
        boolean undo = request.action() == Action.VOLUME_UNDO;
        int count;
        if (undo) count = batches.undoSelection(player, before.keySet());
        else if (request.action() == Action.DECAL) {
            count =
                    batches.commit(
                            player,
                            new BatchEdits.Plan(
                                    request.dimension(),
                                    player.getUUID(),
                                    before,
                                    DecalEdits.resolve(request, before)));
        } else {
            var patch = VolumePatch.decode(request.text());
            var base = selection.read(player.serverLevel());
            boolean add = request.action() == Action.VOLUME_ADD;
            var choice =
                    selection.choices(base, patch.faces(), add).stream()
                            .filter(c -> c.seed().equals(patch.seed()))
                            .findFirst()
                            .orElseThrow(() -> new Problem("history.seed"));
            var split = BodyPartition.indexed(choice.result());
            var after =
                    changes(
                            selection,
                            add,
                            split,
                            BodyPartition.split(choice.region()),
                            before,
                            fill);
            count =
                    batches.commit(
                            player,
                            new BatchEdits.Plan(
                                    request.dimension(), player.getUUID(), before, after));
        }
        return new Wire.Reply(
                request.id(),
                request.dimension(),
                undo ? Messages.text("reply.undo") : Messages.text("reply.commit", count),
                Wire.Status.OK,
                null,
                0,
                List.of());
    }

    static Map<BlockPos, BatchEdits.State> changes(
            Selection selection,
            boolean add,
            BodyPartition.Parts split,
            Map<V, Mesh> region,
            Map<BlockPos, BatchEdits.Snapshot> before,
            BlockState fill) {
        var result = split.cells();
        var sources = new IdentityHashMap<Face, Surface>();

        var after = new LinkedHashMap<BlockPos, BatchEdits.State>();
        for (V offset : region.keySet()) {
            BlockPos p = selection.min().offset(WorldQueries.pos(offset));
            if (!before.containsKey(p)) throw new Problem("edit.outside_volume");
            var old = before.get(p).state();
            Mesh mesh = result.get(offset);
            if (!add && old.block().isAir() || add && mesh == null)
                throw new Problem("edit.changed");
            BlockState block =
                    mesh == null
                            ? Blocks.AIR.defaultBlockState()
                            : old.block().isAir() ? fill : old.block();
            Design design =
                    mesh == null || mesh == Mesh.CUBE
                            ? Design.CUBE
                            : new Design(new Form(mesh), List.of());
            if (mesh != null) design = old.design().reshape(design.shape(), List.of());
            Face face = split.sources().get(offset);
            Surface.Binding link = null;
            if (old.design().shape().mesh().equals(design.shape().mesh())) link = old.surface();
            else if (face != null)
                link =
                        sources.computeIfAbsent(
                                        face,
                                        f ->
                                                Surface.create(
                                                        Coordinates.v(selection.min()),
                                                        f,
                                                        add ? Surface.Kind.ADD : Surface.Kind.CUT))
                                .bind(Coordinates.v(p), design);
            var next = new BatchEdits.State(block, design, null, link);
            if (!next.equals(old)) after.put(p, next);
        }
        return after;
    }
}
