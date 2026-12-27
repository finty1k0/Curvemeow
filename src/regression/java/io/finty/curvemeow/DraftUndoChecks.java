package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.geometry.*;

import java.util.*;

final class DraftUndoChecks {
    private static void pick(Draft d, V... points) {
        for (V p : points) {
            d.aim(p);
            d.select();
        }
    }

    static void run() {
        var d = new Draft();
        d.pen(3);
        if (!d.curved()) d.toggleCurve();
        pick(d, V.ZERO, V.X);
        ok(d.undoAddition() && d.points().equals(List.of(V.ZERO)));
        pick(d, V.X, V.Y);
        ok(d.undoAddition() && d.active() == null && !d.undoAddition());
        pick(d, V.ZERO, V.X, V.Y);
        d.select();
        Face first = d.faces().get(0);
        for (boolean accept : List.of(false, true)) {
            pick(d, V.X, V.ZERO, V.Z);
            d.selectNode();
            d.move(1, 1, V.AXES);
            ok(!d.faces().get(0).equals(first));
            if (accept) d.select();
            ok(d.undoAddition() && d.faces().equals(List.of(first)));
        }
        // Ctrl+Z after a redirected eraser operation must never resurrect that face.
        pick(d, V.X, V.ZERO, V.Z);
        d.selectNode();
        d.move(1, 1, V.AXES);
        d.select();
        d.erase(new V(.25, .5, -1), V.Z.mul(3));
        ok(d.faces().size() == 1 && d.undoAddition() && d.faces().isEmpty());
        ok(!d.undoAddition());
        System.out.println("DRAFT UNDO PASS");
    }
}
