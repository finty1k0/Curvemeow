package io.finty.curvemeow.client;

import io.finty.curvemeow.forge.Selection;

/** Publish the dimension and selection together to add-ons reading on the server thread. */
final class ActiveSelection {
    private record Snapshot(Selection box, String dimension) {}

    private static volatile Snapshot current;

    private ActiveSelection() {}

    static void publish(Selection box, String dimension) {
        current = box == null ? null : new Snapshot(box, dimension);
    }

    static Selection get(String dimension) {
        var snapshot = current;
        return snapshot != null && dimension.equals(snapshot.dimension()) ? snapshot.box() : null;
    }
}
