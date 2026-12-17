package io.fin1k0.curvemeow.client;

import static org.lwjgl.glfw.GLFW.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.*;
import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.sync.*;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

/** An independent brush. No surface selection is needed, and no mesh is sent by the client. */
final class VoxelTool {
    private static VoxelCursor.Lock lock;
    private static net.minecraft.client.multiplayer.ClientLevel lockedLevel;

    record View(VoxelCursor remove, VoxelCursor add, boolean locked, boolean reachable, int grid) {}

    static boolean held(EditSession s) {
        return s.mc.level != null
                && s.mc.player != null
                && s.mc.player.isCreative()
                && ToolKind.of(s.mc.player.getMainHandItem()) == ToolKind.VOXEL;
    }

    static boolean active(EditSession s) {
        return held(s) && !s.hasWork() && s.firstCorner() == null;
    }

    static void unlock() {
        lock = null;
        lockedLevel = null;
    }

    static void tick(EditSession s) {
        if (lock != null
                && (s.mc.level != lockedLevel
                        || !active(s)
                        || lock.cell().grid() != ClientConfig.GRID_RESOLUTION.get())) unlock();
    }

    static View view(EditSession s) {
        var mc = s.mc;
        int grid = ClientConfig.GRID_RESOLUTION.get();
        if (lock != null && lockedLevel == mc.level && lock.cell().grid() == grid) {
            var cell = lock.cell();
            return new View(cell, cell, true, aimed(s, WorldQueries.pos(cell.block())), grid);
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return new View(null, null, false, false, grid);
        V block = Coordinates.v(hit.getBlockPos()),
                local = Coordinates.v(hit.getLocation()).minus(block);
        var side = hit.getDirection();
        V normal = new V(side.getStepX(), side.getStepY(), side.getStepZ());
        return new View(
                VoxelCursor.pick(block, local, normal, grid, false),
                VoxelCursor.pick(block, local, normal, grid, true),
                false,
                true,
                grid);
    }

    // Intersect the entire block, including holes and the empty block left by the last removal.
    // An intervening hit still clips the ray before it reaches the locked block.
    private static boolean aimed(EditSession s, BlockPos pos) {
        var mc = s.mc;
        if (mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK
                && pos.equals(hit.getBlockPos())) return true;
        Vec3 start = mc.player.getEyePosition();
        double reach = mc.gameMode.getPickRange();
        Vec3 end = start.add(mc.player.getLookAngle().scale(reach));
        var box = new AABB(pos);
        if (box.contains(start)) return true;
        var point = box.clip(start, end);
        if (point.isEmpty()) return false;
        return mc.hitResult == null
                || mc.hitResult.getType() == HitResult.Type.MISS
                || start.distanceToSqr(mc.hitResult.getLocation()) + 1e-5
                        >= start.distanceToSqr(point.get());
    }

    static boolean key(Editor editor, int key, int action, int mods) {
        var s = editor.session;
        if (action == GLFW_RELEASE) return false;
        if (key == GLFW_KEY_ESCAPE && lock != null) {
            unlock();
            return true;
        }
        if (key == GLFW_KEY_Z && (mods & GLFW_MOD_CONTROL) != 0) {
            if (action == GLFW_PRESS)
                editor.attempt(
                        () -> {
                            if (s.hasWork() || s.firstCorner() != null)
                                throw new Problem("tool.unfinished");
                            if (s.pending() == null) {
                                s.reset();
                                editor.send(true);
                            }
                        });
            return true;
        }
        if (key < GLFW_KEY_RIGHT || key > GLFW_KEY_UP) return false;
        if (lock == null) {
            var cell = view(s).remove();
            if (cell == null) return true;
            var camera = s.mc.gameRenderer.getMainCamera();
            lockedLevel = s.mc.level;
            lock =
                    new VoxelCursor.Lock(
                            cell,
                            Draft.directions(
                                    Coordinates.v(camera.getLeftVector()).mul(-1),
                                    Coordinates.v(camera.getUpVector()),
                                    Coordinates.v(camera.getLookVector())));
        }
        boolean horizontal = key == GLFW_KEY_RIGHT || key == GLFW_KEY_LEFT;
        lock =
                lock.move(
                        horizontal ? 0 : (mods & GLFW_MOD_SHIFT) != 0 ? 2 : 1,
                        key == GLFW_KEY_RIGHT || key == GLFW_KEY_UP ? 1 : -1);
        return true;
    }

    static void click(Editor editor, boolean add) {
        EditSession s = editor.session;
        if (s.pending() != null) throw new Problem("hud.wait");
        if (s.hasWork() || s.firstCorner() != null) throw new Problem("tool.unfinished");
        var view = view(s);
        if (!view.reachable()) throw new Problem(view.locked() ? "voxel.aim" : "draft.aim");
        var cell = add ? view.add() : view.remove();
        var pos = WorldQueries.pos(cell.block());
        var state = s.mc.level.getBlockState(pos);
        if (!state.isAir() && !Materials.allowed(state.getBlock()))
            throw new Problem("edit.material", pos.toShortString());
        if (!add && state.isAir()) throw new Problem("voxel.empty");
        if (s.target() != null) editor.stop();
        editor.direct(pos, Action.VOXEL, new VoxelPatch(cell.grid(), cell.index(), add).encode());
    }
}
