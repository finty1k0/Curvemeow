package io.finty.curvemeow.server;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.server.BatchEdits.Conflict;
import io.finty.curvemeow.server.BatchEdits.Snapshot;
import io.finty.curvemeow.server.EditHistory.Action;
import io.finty.curvemeow.server.EditHistory.Transaction;

import net.minecraft.core.BlockPos;

import java.util.*;

/** One session's bounded history. Looking up a replay never consumes the entry. */
final class BatchHistory {
    private final LinkedList<Transaction> undo = new LinkedList<>();
    private final LinkedList<Transaction> redo = new LinkedList<>();
    private final int capacity;

    BatchHistory(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("History capacity must be positive");
        this.capacity = capacity;
    }

    void remember(Transaction entry) {
        undo.push(entry);
        if (undo.size() > capacity) undo.removeLast();
        redo.clear();
    }

    private LinkedList<Transaction> source(Action action) {
        return switch (action) {
            case UNDO -> undo;
            case REDO -> redo;
            case COMMIT -> throw new IllegalArgumentException("Expected undo or redo");
        };
    }

    Optional<Transaction> peek(Action action) {
        return Optional.ofNullable(source(action).peek());
    }

    void checkSelection(Set<BlockPos> positions) {
        if (undo.isEmpty() || !undo.peek().after().cells().keySet().equals(positions))
            throw new Problem("edit.volume_undo");
    }

    Transaction forReplay(Action action, String dimension, UUID expected) {
        var last = source(action).peek();
        if (last == null || !last.after().dimension().equals(dimension))
            throw new Problem(action == Action.UNDO ? "edit.undo" : "edit.redo");
        if (expected != null && !expected.equals(last.id()))
            throw new IllegalArgumentException("History entry changed");
        return last;
    }

    // Queued replays always require an exact ID. The task also checks the plan's actor and
    // dimension.
    Transaction forTask(Action action, UUID expected) {
        var last = source(action).peek();
        if (last == null || !last.id().equals(expected))
            throw new IllegalArgumentException("History entry changed");
        return last;
    }

    /** Move only after verification. A queued task ID never replaces the logical transaction ID. */
    Transaction replayed(Action action, Transaction last, Transaction applied) {
        var source = source(action);
        var destination = action == Action.UNDO ? redo : undo;
        var restored =
                last.id().equals(applied.id())
                        ? applied
                        : new Transaction(
                                last.id(),
                                applied.before(),
                                applied.after(),
                                applied.changed(),
                                applied.group());
        source.pop();
        relink(source, last.before(), restored.after());
        destination.push(restored);
        return restored;
    }

    int rebase(EditSnapshot previous, EditSnapshot current) {
        return relink(undo, previous, current) + relink(redo, previous, current);
    }

    int rebaseRestored(
            UUID actor,
            String dimension,
            Map<BlockPos, Snapshot> original,
            Map<BlockPos, Snapshot> restored) {
        if (!original.keySet().equals(restored.keySet()))
            throw new IllegalArgumentException("Different snapshot scope");
        original.forEach(
                (pos, first) -> {
                    var last = restored.get(pos);
                    if (!pos.equals(first.stamp().pos())
                            || !pos.equals(last.stamp().pos())
                            || first.stamp().epoch() == 0
                            || last.stamp().epoch() == 0
                            || !first.state().block().equals(last.state().block())
                            || !Objects.equals(first.state().group(), last.state().group())
                            || !Objects.equals(first.state().surface(), last.state().surface())
                            || !first.state().design().sameContent(last.state().design()))
                        throw new Conflict(pos);
                });
        var before = new EditSnapshot(dimension, actor, original);
        var after = new EditSnapshot(dimension, actor, restored);
        return rebase(before, after);
    }

    private static int relink(
            List<Transaction> stack, EditSnapshot previous, EditSnapshot current) {
        int count = 0;
        for (var it = stack.listIterator(); it.hasNext(); ) {
            var entry = it.next();
            var updated = entry.relink(previous, current);
            if (entry != updated) {
                it.set(updated);
                count++;
            }
        }
        return count;
    }
}
