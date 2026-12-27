package io.finty.curvemeow.server;

import static io.finty.curvemeow.forge.WorldQueries.*;
import static io.finty.curvemeow.server.BatchEdits.MAX_TARGETS;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.server.BatchEdits.*;
import io.finty.curvemeow.templates.*;
import io.finty.curvemeow.templates.Mpd.Group;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.*;

/** Read authoritative snapshots and preflight complete batches or individual loaded pages. */
final class BatchValidation {
    private BatchValidation() {}

    static Snapshot expected(ServerPlayer player, CellVersion target) {
        Snapshot actual = read(player, target.pos());
        if (!actual.stamp().equals(target)) throw new Conflict(target.pos());
        return actual;
    }

    static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    static Snapshot read(ServerPlayer player, BlockPos p) {
        ServerLevel l = player.serverLevel();
        require(
                l.getServer().isSameThread() && player.isCreative() && player.isAlive(),
                "Creative server thread required");
        if (!l.isInWorldBounds(p) || !l.hasChunkAt(p) || !l.getWorldBorder().isWithinBounds(p))
            throw new Problem("edit.bounds");
        if (!l.mayInteract(player, p)) throw new Problem("edit.access");
        var block = l.getBlockState(p);
        if (!block.is(Blocks.AIR) && !Materials.allowed(block.getBlock()))
            throw new Problem("edit.material", p.toShortString());
        CellVersion version = CellVersion.at(l, p);
        if (version.epoch() == 0) throw new Problem("edit.bounds");
        var group = Cells.of(l).group(p);
        var stored = WorldStorage.store(l).region(WorldStorage.region(l, p)).get(Coordinates.v(p));
        require(
                stored == null
                        || stored.revision() == version.revision()
                                && stored.block().equals(version.block())
                                && Objects.equals(stored.group(), group),
                "Mismatched storage at " + p);
        var cell = Cells.of(l).at(p);
        return new Snapshot(
                new State(
                        l.getBlockState(p),
                        current(l, p),
                        group,
                        cell == null ? null : cell.surface()),
                version);
    }

    static Set<BlockPos> members(ServerLevel l, UUID id) {
        require(l.getServer().isSameThread(), "Server thread required");
        Set<BlockPos> positions = new HashSet<>();
        WorldStorage.store(l).members(dim(l), id).keySet().forEach(v -> positions.add(pos(v)));
        return Set.copyOf(positions);
    }

    static void groups(ServerLevel l, Plan plan) {
        Map<UUID, Set<BlockPos>> prior = new HashMap<>(), next = new HashMap<>();
        Map<UUID, Group> sizes = new HashMap<>();
        plan.before()
                .forEach(
                        (p, s) -> {
                            Group old = s.state().group(),
                                    g = plan.after().getOrDefault(p, s.state()).group();
                            if (old != null)
                                prior.computeIfAbsent(old.id(), k -> new HashSet<>()).add(p);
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
        require(Mpd.read(text).design().sameContent(d), "Design does not round-trip");
        return text.length();
    }

    private static boolean blocked(ServerLevel l, BlockPos p, Design design) {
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

    static void validate(ServerPlayer player, Plan plan) {
        if (plan.before().size() > MAX_TARGETS) {
            for (var part : parts(plan)) validatePart(player, part, false);
        } else validatePart(player, plan, false);
        groups(player.serverLevel(), plan);
    }

    static List<Plan> parts(Plan plan) {
        var chunks = new TreeMap<Long, List<BlockPos>>();
        for (var p : plan.before().keySet())
            chunks.computeIfAbsent(
                            net.minecraft.core.SectionPos.asLong(
                                    p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4),
                            k -> new ArrayList<>())
                    .add(p);
        var result = new ArrayList<Plan>();
        for (var list : chunks.values()) {
            list.sort(BlockPos::compareTo);
            for (int i = 0; i < list.size(); i += MAX_TARGETS) {
                var before = new LinkedHashMap<BlockPos, Snapshot>();
                var after = new LinkedHashMap<BlockPos, State>();
                for (var p : list.subList(i, Math.min(list.size(), i + MAX_TARGETS))) {
                    before.put(p, plan.before().get(p));
                    if (plan.after().containsKey(p)) after.put(p, plan.after().get(p));
                }
                result.add(new Plan(plan.dimension(), plan.actor(), before, after));
            }
        }
        return result;
    }

    /** Preflight a loaded page of a larger preview. Check the combined groups separately. */
    static void validatePage(ServerPlayer player, Plan page) {
        require(page.before().size() <= MAX_TARGETS, "Oversized preview page");
        validatePart(player, page, true);
    }

    /** Validate membership against storage once all pages have been assembled. */
    static void validateGroups(ServerPlayer player, Plan plan) {
        var level = player.serverLevel();
        checkScope(player, level, plan);
        groups(level, plan);
    }

    private static void checkScope(ServerPlayer player, ServerLevel level, Plan plan) {
        require(
                level.getServer().isSameThread()
                        && plan.actor().equals(player.getUUID())
                        && plan.dimension().equals(dim(level)),
                "Player or dimension changed");
    }

    private static void validatePart(ServerPlayer player, Plan plan, boolean allowReload) {
        ServerLevel l = player.serverLevel();
        checkScope(player, l, plan);
        int cost = 0;
        for (var e : plan.before().entrySet()) {
            BlockPos p = e.getKey();
            var actual = read(player, p);
            if (!(allowReload ? e.getValue().matchesReload(actual) : e.getValue().equals(actual)))
                throw new Conflict(p);
            State old = e.getValue().state(), target = plan.after().get(p);
            if (target == null) continue;
            if (target.surface() != null)
                require(
                        !target.design().equals(Design.CUBE)
                                && target.surface().matches(Coordinates.v(p), target.design()),
                        "Invalid surface member");
            require(
                    old.block().is(Blocks.AIR)
                            || target.block().is(Blocks.AIR)
                            || old.block().equals(target.block())
                            || old.group() != null
                            || target.group() != null,
                    "Occupied by another material");
            if (!target.design().decals().isEmpty() && !old.design().equals(target.design())) {
                for (var layer : target.design().decals()) {
                    var id = layer.style().material();
                    if (!id.startsWith("#") && !old.design().decals().contains(layer))
                        Materials.decalBlock(id);
                }
                io.finty.curvemeow.decoration.SurfacePartition.bake(
                        target.design().shape(), target.design().decals());
            }
            if (!target.block().isAir() && blocked(l, p, target.design()))
                throw new Problem("edit.overlap");
            cost += bytes(old.design()) + bytes(target.design());
            if (cost > 8 << 20) throw new Problem("edit.limit");
        }
    }
}
