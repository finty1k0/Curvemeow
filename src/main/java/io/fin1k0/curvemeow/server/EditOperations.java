package io.fin1k0.curvemeow.server;

import static io.fin1k0.curvemeow.forge.WorldQueries.*;
import static io.fin1k0.curvemeow.sync.Wire.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;

import java.util.*;

/** Compute proposed designs. Validation, persistence and publication stay with the transaction. */
final class EditOperations {
    static Map<BlockPos, Design> resolve(ServerLevel l, Request r) {
        Map<BlockPos, Design> changes = new LinkedHashMap<>();
        BlockPos p = r.targets().get(0).pos();
        switch (r.action()) {
            case APPLY -> changes.put(p, Mpd.read(r.text()).apply(current(l, p)));
            case RESET -> changes.put(p, Design.CUBE);
            case CUT_POSITIVE, CUT_NEGATIVE, BATCH_ADD -> {
                var item = Mpd.read(r.text()).design().shape().parts().get(0);
                BlockPos anchor = p.subtract(pos(item.delta()));
                var pieces = Fragments.split(item.face());
                boolean add = r.action() == Action.BATCH_ADD;
                Set<BlockPos> supplied = new HashSet<>();
                r.targets().forEach(t -> supplied.add(t.pos()));
                pieces.forEach(
                        (offset, patch) -> {
                            var q = anchor.offset(pos(offset));
                            if (!supplied.contains(q)) throw new Problem("edit.targets");
                            var before = current(l, q);
                            var choice =
                                    BatchCut.choose(
                                            before, patch, add, r.action() == Action.CUT_POSITIVE);
                            var steps = new ArrayList<>(before.history());
                            steps.add(new Design.Step(add, patch, choice.seed()));
                            changes.put(q, before.reshape(choice.result(), steps));
                        });
            }
            case SPLIT, REBUILD -> {
                var part = Mpd.read(r.text()).design().shape().parts().get(0);
                if (r.action() == Action.REBUILD) {
                    var old = current(l, p).shape().parts().get(0);
                    BlockPos anchor = p.subtract(pos(old.delta()));
                    Map<V, Form> group = new HashMap<>();
                    for (V d : Fragments.split(old.face()).keySet()) {
                        BlockPos q = anchor.offset(pos(d));
                        if (!l.hasChunkAt(q)) throw new Problem("edit.missing");
                        group.put(d, current(l, q).shape());
                        changes.put(q, Design.CUBE);
                    }
                    Fragments.join(group);
                }
                BlockPos anchor = p.subtract(pos(part.delta()));
                Fragments.split(part.face())
                        .forEach(
                                (d, f) ->
                                        changes.put(
                                                anchor.offset(pos(d)), new Design(f, List.of())));
            }
            default -> throw new Problem("edit.unknown");
        }
        return changes;
    }
}
