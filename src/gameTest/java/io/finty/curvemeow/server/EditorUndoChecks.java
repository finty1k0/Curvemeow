package io.finty.curvemeow.server;

import com.mojang.authlib.GameProfile;

import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.sync.Action;
import io.finty.curvemeow.sync.Wire;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("curvemeow")
@PrefixGameTestTemplate(false)
public final class EditorUndoChecks {
    private static Wire.Request request(String dimension, Action action) {
        return new Wire.Request(UUID.randomUUID(), dimension, action, List.of(), "");
    }

    @GameTest(template = "empty")
    public static void undoDispatch(GameTestHelper test) {
        var player =
                new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "UndoCheck")) {
                    @Override
                    public boolean isCreative() {
                        return true;
                    }
                };
        String dim = WorldQueries.dim(test.getLevel());
        var calls = new ArrayList<String>();
        var request = request(dim, Action.UNDO);
        try (var pass =
                        EditorUndo.register(
                                p -> {
                                    if (p == player) calls.add("pass");
                                    return false;
                                });
                var handle =
                        EditorUndo.register(
                                p -> {
                                    if (p != player) return false;
                                    calls.add("handled");
                                    return true;
                                });
                var last =
                        EditorUndo.register(
                                p -> {
                                    if (p == player) calls.add("unexpected");
                                    return false;
                                })) {
            var ok = Edits.evaluate(player, request);
            test.assertTrue(ok.accepted() && ok.id().equals(request.id()), "undo reply");
            test.assertTrue(Edits.evaluate(player, request) == ok, "duplicate dispatch");
            test.assertTrue(
                    Edits.evaluate(player, request(dim, Action.VOLUME_UNDO)).accepted(),
                    "selection undo");
            Edits.evaluate(player, request("wrong", Action.UNDO));
            Edits.evaluate(player, request(dim, Action.UNKNOWN));
            test.assertTrue(
                    calls.equals(List.of("pass", "handled", "pass", "handled")), "order and scope");
        }
        calls.clear();
        try (var fail =
                        EditorUndo.register(
                                p -> {
                                    if (p != player) return false;
                                    calls.add("failed");
                                    throw new IllegalStateException("conflict");
                                });
                var last = EditorUndo.register(p -> p == player)) {
            var r = request(dim, Action.UNDO);
            var rejected = Edits.evaluate(player, r);
            test.assertTrue(
                    rejected.status() == Wire.Status.REJECTED
                            && Edits.evaluate(player, r) == rejected,
                    "failure reply");
        }
        test.assertFalse(
                Edits.evaluate(player, request(dim, Action.UNDO)).accepted(),
                "empty native history");
        test.assertTrue(calls.equals(List.of("failed")), "unregistered handlers");
        test.succeed();
    }
}
