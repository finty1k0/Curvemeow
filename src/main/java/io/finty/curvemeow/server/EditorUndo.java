package io.finty.curvemeow.server;

import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/** Routes synchronous editor undo requests to integrations with a shared history. */
public final class EditorUndo {
    private static final CopyOnWriteArrayList<Predicate<ServerPlayer>> handlers =
            new CopyOnWriteArrayList<>();

    private EditorUndo() {}

    /**
     * Handlers run in registration order on the server thread, after request deduplication and
     * player validation. Return true after handling the undo, false to pass it on without changing
     * state. A runtime exception rejects this request without attempting another undo. Close the
     * subscription to unregister. Incremental volume jobs retain their own replay path.
     */
    public static EditHistory.Subscription register(Predicate<ServerPlayer> handler) {
        Objects.requireNonNull(handler);
        Predicate<ServerPlayer> registration = handler::test;
        handlers.add(registration);
        return () -> handlers.remove(registration);
    }

    static boolean handle(ServerPlayer player) {
        for (var handler : handlers) if (handler.test(player)) return true;
        return false;
    }
}
