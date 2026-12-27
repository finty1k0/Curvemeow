package io.finty.curvemeow.client;

import io.finty.curvemeow.editor.Draft;
import io.finty.curvemeow.forge.Selection;
import io.finty.curvemeow.geometry.Face;
import io.finty.curvemeow.geometry.SnapGrid;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.sync.Action;

import net.minecraft.core.BlockPos;

import java.util.*;

/** No running Minecraft instance, camera or graphics context required. */
public final class EditorChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void run() {
        var first = new Selection(BlockPos.ZERO, BlockPos.ZERO.east());
        var next = new Selection(BlockPos.ZERO, BlockPos.ZERO.above());
        ActiveSelection.publish(first, "overworld");
        check(ActiveSelection.get("overworld") == first, "lost selection");
        check(ActiveSelection.get("nether") == null, "wrong dimension");
        ActiveSelection.publish(next, "nether");
        check(
                ActiveSelection.get("overworld") == null && ActiveSelection.get("nether") == next,
                "stale selection");
        ActiveSelection.publish(null, null);
        check(ActiveSelection.get("nether") == null, "selection not cleared");

        Draft draft = new Draft();
        check(
                draft.grid() == 4 && SnapGrid.RESOLUTIONS.equals(List.of(2, 4, 8, 16)),
                "grid defaults");
        draft.setGrid(16);
        draft.changeGrid(1);
        check(draft.grid() == 2, "forward wrap");
        draft.changeGrid(-1);
        check(draft.grid() == 16, "backward wrap");
        draft.setGrid(SnapGrid.DEFAULT);
        Face triangle = Face.of(List.of(V.ZERO, V.X, V.Y), false);
        draft.reopen(triangle);
        var placing = EditorView.Sketch.of(draft);
        draft.select();
        var accepted = EditorView.Sketch.of(draft);
        draft.undoAddition();
        check(placing.active() == triangle && placing.points().size() == 3, "lost active face");
        check(placing.faces().isEmpty(), "later acceptance changed old frame");
        check(accepted.points().isEmpty() && accepted.active() == null, "stale markers");
        check(accepted.faces().equals(List.of(triangle)), "undo changed old frame");

        Preview a = new Preview(Action.APPLY, "a", List.of(), Map.of(), true, null);
        Preview b = new Preview(Action.APPLY, "b", List.of(), Map.of(), true, null);
        var choices = new RegionCandidates(List.of(a, b), false);
        check(choices.follow(-1) == null, "miss highlighted");
        check(choices.follow(0) == a && !choices.manual(), "initial ray");
        choices.cycle();
        check(choices.follow(0) == b && choices.manual(), "manual override lost");
        check(choices.follow(1) == b && !choices.manual(), "override followed a moving ray");
        choices.cycle();
        check(choices.follow(1) == a && choices.manual(), "cycle wrap");
        check(choices.follow(-1) == null && !choices.manual(), "miss retained override");
        check(choices.follow(1) == b, "stale choice after reacquiring ray");
        check(!new RegionCandidates(List.of(a), false).loneFill(), "cut bypassed aiming");
        Preview fill = new Preview(Action.APPLY, "fill", List.of(), Map.of(), false, null);
        check(new RegionCandidates(List.of(fill), true).loneFill(), "lost single fill");
        System.out.println("EDITOR SNAPSHOT AND REGION PASS");
    }
}
