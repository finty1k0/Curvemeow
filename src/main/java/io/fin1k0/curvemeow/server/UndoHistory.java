package io.fin1k0.curvemeow.server;

import static io.fin1k0.curvemeow.forge.WorldQueries.*;
import static io.fin1k0.curvemeow.sync.Wire.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.CellVersion;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;

import java.util.*;

final class UndoHistory {
    record Undo(
            String dimension,
            List<CellVersion> versions,
            List<CellVersion> before,
            Map<BlockPos, Design> previous) {}

    private final Deque<Undo> stack = new ArrayDeque<>();

    Undo latest(ServerLevel level) {
        if (stack.isEmpty() || !stack.peek().dimension.equals(dim(level)))
            throw new Problem("edit.undo");
        return stack.peek();
    }

    void committed(
            ServerLevel l,
            boolean back,
            List<CellVersion> versions,
            Map<BlockPos, Design> previous) {
        if (back) {
            // Only rebase predecessors that still reference the exact version just restored.
            var restored = stack.pop();
            Map<CellVersion, CellVersion> rewrite = new HashMap<>();
            for (CellVersion old : restored.before())
                rewrite.put(old, CellVersion.at(l, old.pos()));
            var rebased = new ArrayDeque<Undo>();
            for (var earlier : stack) {
                var valid =
                        earlier.dimension.equals(dim(l))
                                ? earlier.versions.stream()
                                        .map(t -> rewrite.getOrDefault(t, t))
                                        .toList()
                                : earlier.versions;
                rebased.add(new Undo(earlier.dimension, valid, earlier.before, earlier.previous));
            }
            stack.clear();
            stack.addAll(rebased);
        } else {
            stack.push(
                    new Undo(
                            dim(l),
                            previous.keySet().stream().map(p -> CellVersion.at(l, p)).toList(),
                            versions,
                            previous));
            if (stack.size() > 32) stack.removeLast();
        }
    }
}
