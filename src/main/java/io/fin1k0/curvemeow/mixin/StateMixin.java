package io.fin1k0.curvemeow.mixin;

import io.fin1k0.curvemeow.forge.*;
import io.fin1k0.curvemeow.geometry.*;

import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class StateMixin {
    @Inject(
            method =
                    "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("HEAD"),
            cancellable = true)
    private void curvemeow$shape(
            BlockGetter l,
            BlockPos p,
            CollisionContext ctx,
            CallbackInfoReturnable<VoxelShape> ret) {
        var cell = Cells.matching(l, p, (BlockState) (Object) this);
        if (cell == null) return;
        var b = cell.hull().box();
        ret.setReturnValue(
                b == null
                        ? Shapes.empty()
                        : Shapes.box(
                                b.lo().x(),
                                b.lo().y(),
                                b.lo().z(),
                                b.hi().x(),
                                b.hi().y(),
                                b.hi().z()));
    }

    // Renderers may compare cached face shapes directly, bypassing Block.shouldRenderFace.
    @Inject(method = "getFaceOcclusionShape", at = @At("HEAD"), cancellable = true)
    private void curvemeow$occlusion(
            BlockGetter level,
            BlockPos pos,
            Direction side,
            CallbackInfoReturnable<VoxelShape> result) {
        if (Cells.matching(level, pos, (BlockState) (Object) this) != null)
            result.setReturnValue(Shapes.empty());
    }

    @Inject(method = "getLightBlock", at = @At("HEAD"), cancellable = true)
    private void curvemeow$light(
            BlockGetter level, BlockPos p, CallbackInfoReturnable<Integer> result) {
        var cell = Cells.matching(level, p, (BlockState) (Object) this);
        if (cell != null)
            result.setReturnValue(cell.fill() >= .999999f ? 15 : cell.mesh().solid() ? 1 : 0);
    }

    @Inject(method = "getShadeBrightness", at = @At("HEAD"), cancellable = true)
    private void curvemeow$shade(
            BlockGetter level, BlockPos p, CallbackInfoReturnable<Float> result) {
        var c = Cells.matching(level, p, (BlockState) (Object) this);
        if (c != null) result.setReturnValue(1f - .8f * c.fill());
    }

    @Inject(method = "isSolidRender", at = @At("HEAD"), cancellable = true)
    private void curvemeow$render(BlockGetter l, BlockPos p, CallbackInfoReturnable<Boolean> ret) {
        if (Cells.matching(l, p, (BlockState) (Object) this) != null) ret.setReturnValue(false);
    }

    @Inject(
            method =
                    "isFaceSturdy(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/SupportType;)Z",
            at = @At("HEAD"),
            cancellable = true)
    private void curvemeow$support(
            BlockGetter l,
            BlockPos p,
            Direction d,
            SupportType type,
            CallbackInfoReturnable<Boolean> ret) {
        var cell = Cells.matching(l, p, (BlockState) (Object) this);
        if (cell == null) return;
        V axis = new V(d.getStepX(), d.getStepY(), d.getStepZ());
        double area = 0;
        for (Tri t : cell.mesh().triangles())
            if (t.normal().dot(axis) > .999999 && t.a().dot(axis) == Math.max(0, axis.dot(V.ONE)))
                area += t.cross().len() / 2;
        ret.setReturnValue(cell.mesh().solid() && area >= .99999999);
    }
}
