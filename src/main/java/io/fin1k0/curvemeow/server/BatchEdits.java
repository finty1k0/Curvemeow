package io.fin1k0.curvemeow.server;

import static io.fin1k0.curvemeow.forge.WorldQueries.*;

import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.forge.CellVersion;
import io.fin1k0.curvemeow.templates.*;
import io.fin1k0.curvemeow.templates.Mpd.Group;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.*;

/** One bounded undo stack per caller session. All access is on the level thread. */
public final class BatchEdits {
    public record State(BlockState block, Design design, Group group) {
        public State {
            Objects.requireNonNull(block);
            if (design == null) design = Design.CUBE;
            if (block.is(Blocks.AIR))
                require(group == null && design.equals(Design.CUBE), "Air cannot carry metadata");
            else require(Materials.allowed(block.getBlock()), "Unsupported material");
        }

        public State grouped(Group g) {
            return new State(block, design, g);
        }
    }

    public record Snapshot(State state, CellVersion stamp) {
        @Deprecated
        public io.fin1k0.curvemeow.sync.Wire.Target version() {
            return io.fin1k0.curvemeow.sync.Wire.Target.from(stamp);
        }
    }

    public record Plan(
            String dimension,
            UUID actor,
            Map<BlockPos, Snapshot> before,
            Map<BlockPos, State> after) {
        public Plan {
            before = Map.copyOf(before);
            after = Map.copyOf(after);
            require(
                    before.size() <= 256 && before.keySet().containsAll(after.keySet()),
                    "Invalid batch targets");
        }
    }

    private record History(Plan reverse, Map<BlockPos, Snapshot> original) {}

    private final Deque<History> history = new ArrayDeque<>();

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    public static Snapshot read(ServerPlayer player, BlockPos p) {
        ServerLevel l = player.serverLevel();
        require(
                l.getServer().isSameThread() && player.isCreative() && player.isAlive(),
                "Creative server thread required");
        require(
                l.isInWorldBounds(p) && l.hasChunkAt(p) && l.getWorldBorder().isWithinBounds(p),
                "Unloaded or out of bounds");
        require(
                player.distanceToSqr(p.getX() + .5, p.getY() + .5, p.getZ() + .5) < 144
                        && l.mayInteract(player, p),
                "Restricted or beyond 12 blocks");
        CellVersion version = CellVersion.at(l, p);
        require(version.epoch() != 0, "Chunk is not ready");
        var group = Cells.of(l).group(p);
        var stored = WorldStorage.store(l).region(WorldStorage.region(l, p)).get(Coordinates.v(p));
        require(
                stored == null
                        || stored.revision() == version.revision()
                                && stored.block().equals(version.block())
                                && Objects.equals(stored.group(), group),
                "Mismatched storage at " + p);
        return new Snapshot(new State(l.getBlockState(p), current(l, p), group), version);
    }

    public static Set<BlockPos> members(ServerLevel l, UUID id) {
        require(l.getServer().isSameThread(), "Server thread required");
        Set<BlockPos> positions = new HashSet<>();
        WorldStorage.store(l).members(dim(l), id).keySet().forEach(v -> positions.add(pos(v)));
        return Set.copyOf(positions);
    }

    private static void groups(ServerLevel l, Plan plan) {
        Map<UUID, Set<BlockPos>> prior = new HashMap<>(), next = new HashMap<>();
        Map<UUID, Group> sizes = new HashMap<>();
        plan.before.forEach(
                (p, s) -> {
                    Group old = s.state.group, g = plan.after.getOrDefault(p, s.state).group;
                    if (old != null) prior.computeIfAbsent(old.id(), k -> new HashSet<>()).add(p);
                    if (g != null) {
                        next.computeIfAbsent(g.id(), k -> new HashSet<>()).add(p);
                        require(
                                sizes.computeIfAbsent(g.id(), k -> g).equals(g),
                                "Inconsistent group size");
                    }
                });
        Set<UUID> ids = new HashSet<>(prior.keySet());
        ids.addAll(next.keySet());
        for (UUID id : ids) {
            require(
                    members(l, id).equals(prior.getOrDefault(id, Set.of())),
                    "Incomplete group " + id);
            if (next.containsKey(id))
                require(next.get(id).size() == sizes.get(id).size(), "Incomplete new group " + id);
        }
    }

    private static int bytes(Design d) {
        if (d.equals(Design.CUBE)) return 0;
        String text = Mpd.template(d, !d.history().isEmpty());
        // Validate bindings, histories and the exact representation that will be sent to clients.
        require(Mpd.read(text).design().equals(d), "Design does not round-trip");
        return text.length();
    }

    static boolean blocked(ServerLevel l, BlockPos p, Design design) {
        var hull = HullCache.hull(design.shape().mesh());
        for (var e :
                l.getEntities(
                        (net.minecraft.world.entity.Entity) null,
                        new AABB(p),
                        e -> e.isAlive() && !e.isSpectator() && !e.noPhysics))
            if (hull.overlaps(Coordinates.box(e.getBoundingBox()).move(Coordinates.v(p).mul(-1))))
                return true;
        return false;
    }

    public static void validate(ServerPlayer player, Plan plan) {
        ServerLevel l = player.serverLevel();
        require(
                l.getServer().isSameThread()
                        && plan.actor.equals(player.getUUID())
                        && plan.dimension.equals(dim(l)),
                "Player or dimension changed");
        int cost = 0;
        for (var e : plan.before.entrySet()) {
            BlockPos p = e.getKey();
            require(
                    read(player, p).equals(e.getValue()),
                    "World changed at " + p.toShortString() + ". Refresh preview");
            State old = e.getValue().state, target = plan.after.get(p);
            if (target == null) continue;
            require(
                    old.block.is(Blocks.AIR)
                            || target.block.is(Blocks.AIR)
                            || old.block.equals(target.block)
                            || old.group != null
                            || target.group != null,
                    "Occupied by another material");
            if (!target.block.isAir())
                require(!blocked(l, p, target.design), "Entity overlap at " + p.toShortString());
            cost += bytes(old.design) + bytes(target.design);
            require(cost <= 8 << 20, "Batch exceeds 8 MiB");
        }
        groups(l, plan);
    }

    // Preflight the entire read set, including unchanged cells, before any world mutation.
    private static History apply(ServerPlayer player, Plan plan) {
        require(!plan.after.isEmpty(), "Nothing to change");
        validate(player, plan);
        ServerLevel level = player.serverLevel();
        Map<BlockPos, State> restore = new LinkedHashMap<>();
        plan.after.keySet().forEach(p -> restore.put(p, plan.before.get(p).state));
        try {
            publish(level, plan.after);
            var expected = new LinkedHashMap<BlockPos, Snapshot>();
            plan.before.forEach(
                    (p, s) -> {
                        var now = read(player, p);
                        require(
                                now.state.equals(plan.after.getOrDefault(p, s.state)),
                                "Block changed during placement");
                        expected.put(p, now);
                    });
            return new History(
                    new Plan(plan.dimension, plan.actor, expected, restore), plan.before);
        } catch (RuntimeException failure) {
            try {
                publish(level, restore);
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    public int commit(ServerPlayer player, Plan plan) {
        history.push(apply(player, plan));
        if (history.size() > 8) history.removeLast();
        return plan.after.size();
    }

    int undoSelection(ServerPlayer player, Set<BlockPos> positions) {
        if (history.isEmpty() || !history.peek().reverse.before.keySet().equals(positions))
            throw new io.fin1k0.curvemeow.diagnostic.Problem("edit.volume_undo");
        return undo(player);
    }

    public int undo(ServerPlayer player) {
        require(!history.isEmpty(), "No world commit in this session");
        var last = history.peek();
        var restored = apply(player, last.reverse);
        history.pop();
        // Link only exact predecessor versions. External edits must still invalidate undo.
        var rebased = new ArrayDeque<History>();
        for (var h : history) {
            Plan earlier = h.reverse;
            var expected = new HashMap<>(earlier.before);
            if (earlier.dimension.equals(last.reverse.dimension)
                    && earlier.actor.equals(last.reverse.actor))
                restored.reverse.before.forEach(
                        (p, s) -> expected.replace(p, last.original.get(p), s));
            rebased.add(
                    new History(
                            new Plan(earlier.dimension, earlier.actor, expected, earlier.after),
                            h.original));
        }
        history.clear();
        history.addAll(rebased);
        return last.reverse.after.size();
    }

    private static void publish(ServerLevel level, Map<BlockPos, State> next) {
        var cells = Cells.of(level);
        var changes = new LinkedHashMap<BlockPos, Cells.Cell>();
        next.forEach(
                (p, s) ->
                        changes.put(
                                p,
                                s.design.equals(Design.CUBE)
                                        ? null
                                        : new Cells.Cell(
                                                s.block.getBlock(),
                                                s.design,
                                                cells.revision(p) + 1)));
        next.forEach((p, s) -> WorldSync.place(level, p, s.block));
        next.forEach((p, s) -> cells.group(p, s.group));
        WorldSync.publish(level, changes);
        next.forEach((p, s) -> level.updateNeighborsAt(p, s.block.getBlock()));
    }
}
