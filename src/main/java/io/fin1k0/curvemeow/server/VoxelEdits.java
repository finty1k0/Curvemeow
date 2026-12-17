package io.fin1k0.curvemeow.server;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.Materials;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.modeling.VoxelMesh;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.Design;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.*;

import java.util.*;

/** Use the ordinary single-edit transaction so removal of the last bit is undoable. */
final class VoxelEdits {
    static int apply(ServerPlayer player, Wire.Request request, BatchEdits edits) {
        if (request.targets().size() != 1) throw new Problem("edit.targets");
        var target = request.targets().get(0);
        var before = BatchEdits.expected(player, target);
        var old = before.state();
        if (old.group() != null) throw new Problem("edit.volume_group");
        var patch = VoxelPatch.decode(request.text());
        Mesh mesh =
                VoxelMesh.edit(
                        old.block().isAir() ? null : old.design().shape().mesh(),
                        patch.grid(),
                        patch.index(),
                        patch.add());
        Block block = old.block().getBlock();
        if (mesh == null) block = Blocks.AIR;
        else if (old.block().isAir()) {
            block =
                    player.getOffhandItem().getItem() instanceof BlockItem item
                            ? item.getBlock()
                            : Blocks.STONE;
            if (!Materials.allowed(block))
                throw new Problem("edit.material", target.pos().toShortString());
        }
        Design design =
                mesh == null ? Design.CUBE : old.design().reshape(new Form(mesh), List.of());
        var after = new BatchEdits.State(block.defaultBlockState(), design, null);
        return edits.commit(
                player,
                new BatchEdits.Plan(
                        request.dimension(),
                        player.getUUID(),
                        Map.of(target.pos(), before),
                        Map.of(target.pos(), after)));
    }
}
