package io.fin1k0.curvemeow.server;

import io.fin1k0.curvemeow.decoration.*;
import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;

import net.minecraft.core.BlockPos;

import java.util.*;

/** Resolve against the same versioned read set used by the ordinary edit transaction. */
final class DecalEdits {
    static Map<BlockPos, BatchEdits.State> resolve(
            Wire.Request request, Map<BlockPos, BatchEdits.Snapshot> before) {
        var origin = request.targets().get(0).pos();
        var stroke = DecalPatch.decode(request.text());
        Map<V, Form> forms = new LinkedHashMap<>();
        before.forEach(
                (p, s) -> {
                    if (!s.state().block().isAir())
                        forms.put(Coordinates.v(p.subtract(origin)), s.state().design().shape());
                });
        if (!forms.containsKey(stroke.cell())) throw new Problem("decal.face");
        Map<BlockPos, BatchEdits.State> after = new LinkedHashMap<>();
        if (stroke.material().isEmpty()) {
            var pos = origin.offset(WorldQueries.pos(stroke.cell()));
            var old = before.get(pos).state();
            var layers = new ArrayList<>(old.design().decals());
            layers.remove(layers.lastIndexOf(stroke.pick(old.design().shape(), layers)));
            after.put(
                    pos, new BatchEdits.State(old.block(), old.design().withDecals(layers), null));
        } else {
            if (!stroke.material().startsWith("#")) Materials.decalBlock(stroke.material());
            for (var part : stroke.place(forms)) {
                var pos = origin.offset(WorldQueries.pos(part.cell()));
                var old = after.getOrDefault(pos, before.get(pos).state());
                var layers = new ArrayList<>(old.design().decals());
                layers.add(part.decal());
                after.put(
                        pos,
                        new BatchEdits.State(old.block(), old.design().withDecals(layers), null));
            }
        }
        return after;
    }
}
