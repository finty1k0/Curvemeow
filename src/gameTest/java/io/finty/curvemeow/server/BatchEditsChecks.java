package io.finty.curvemeow.server;

import com.mojang.authlib.GameProfile;

import io.finty.curvemeow.server.BatchEdits.*;
import io.finty.curvemeow.server.EditHistory.Action;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.gametest.*;

import java.util.*;

@GameTestHolder("curvemeow")
@PrefixGameTestTemplate(false)
public final class BatchEditsChecks {
    private static final State STONE = new State(Blocks.STONE.defaultBlockState(), null, null);
    private static final State AIR = new State(Blocks.AIR.defaultBlockState(), null, null);

    private static ServerPlayer player(GameTestHelper test) {
        return new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "BatchCheck")) {
            @Override
            public boolean isCreative() {
                return true;
            }
        };
    }

    private static Plan plan(
            ServerPlayer player, BlockPos pos, State state, BlockPos... dependencies) {
        var reads = new ArrayList<>(List.of(dependencies));
        reads.add(pos);
        var before = EditSnapshot.capture(player, reads);
        return new Plan(before.dimension(), before.actor(), before.cells(), Map.of(pos, state));
    }

    @GameTest(template = "empty")
    public static void failedBranch(GameTestHelper test) {
        var player = player(test);
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        var other = pos.east();
        var edits = new BatchEdits(1);
        var events = new ArrayList<Action>();
        try (var sub =
                EditHistory.listen(
                        (p, session, action, tx) -> {
                            if (session == edits) events.add(action);
                        })) {
            edits.commit(player, plan(player, pos, STONE));
            var id = edits.peekUndo().orElseThrow().id();
            edits.undoTracked(player, id);
            var stale = plan(player, pos, STONE, other);
            test.getLevel().setBlockAndUpdate(other, STONE.block());
            try {
                edits.commit(player, stale);
                test.fail("An unchanged dependency was not validated");
            } catch (Conflict conflict) {
                test.assertTrue(conflict.position().equals(other), "wrong conflict position");
            }
            test.assertTrue(test.getLevel().isEmptyBlock(pos), "partial write");
            test.assertTrue(
                    edits.peekUndo().isEmpty() && edits.peekRedo().orElseThrow().id().equals(id),
                    "redo lost on failure");
            edits.redoTracked(player, id);
            edits.commit(player, plan(player, pos, AIR));
            edits.undo(player);
            test.assertTrue(edits.peekUndo().isEmpty(), "capacity was exceeded");
            edits.commit(player, plan(player, pos, AIR));
            test.assertTrue(edits.peekRedo().isEmpty(), "new branch kept stale redo");
            test.assertTrue(
                    events.equals(
                            List.of(
                                    Action.COMMIT,
                                    Action.UNDO,
                                    Action.REDO,
                                    Action.COMMIT,
                                    Action.UNDO,
                                    Action.COMMIT)),
                    "unexpected history notifications");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "mixed_replay", timeoutTicks = 600)
    public static void mixedReplay(GameTestHelper test) {
        var player = player(test);
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        var edits = new BatchEdits(2);
        edits.commit(player, plan(player, pos, STONE));
        var first = edits.peekUndo().orElseThrow().id();
        edits.commit(player, plan(player, pos, AIR));
        var second = edits.peekUndo().orElseThrow().id();
        var completed = new ArrayList<UUID>();
        var task =
                edits.submitReplay(
                        player,
                        false,
                        second,
                        progress -> {
                            if (progress.state().equals("completed") && !EditTasks.busy(player)) {
                                completed.add(edits.peekRedo().orElseThrow().id());
                            }
                        });
        test.onEachTick(
                () -> {
                    EditTasks.advance(player);
                    var status = EditTasks.control(player, task, "get");
                    if (!status.done()) {
                        test.assertTrue(
                                edits.peekUndo().orElseThrow().id().equals(second)
                                        && edits.peekRedo().isEmpty(),
                                "history moved before verification");
                        return;
                    }
                    test.assertTrue(
                            completed.equals(List.of(second)),
                            "wrong callback order or ID: " + status);
                    edits.undoTracked(player, first);
                    edits.redoTracked(player, first);
                    edits.redoTracked(player, second);
                    test.assertTrue(
                            test.getLevel().isEmptyBlock(pos) && edits.peekRedo().isEmpty(),
                            "mixed replay failed");
                    test.succeed();
                });
    }

    @GameTest(template = "empty")
    public static void externalQueue(GameTestHelper test) {
        var player = player(test);
        var id = UUID.randomUUID();
        var calls = new ArrayList<String>();
        EditTasks.submitExternal(
                player,
                new EditTasks.External() {
                    String state = "applying";

                    public EditTasks.Progress info() {
                        return new EditTasks.Progress(id, state, 1, 0, 0, 1, null);
                    }

                    public void tick(ServerPlayer p, boolean cancel) {
                        calls.add(cancel ? "cancel" : "tick");
                        state = cancel ? "cancelled" : "paused";
                    }

                    public void finished(ServerPlayer p) {
                        if (!EditTasks.busy(p) && EditTasks.control(p, id, "get").done())
                            calls.add("released");
                    }
                });
        var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player);
        EditEvents.tick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, player));
        test.assertTrue(calls.isEmpty(), "External task ran before tick end");
        EditEvents.tick(end);
        EditEvents.tick(end);
        test.assertTrue(calls.equals(List.of("tick")), "Pause did not hold the task");
        EditTasks.control(player, id, "cancel");
        EditEvents.tick(end);
        test.assertTrue(calls.equals(List.of("tick", "cancel", "released")), "Callback order");
        test.succeed();
    }
}
