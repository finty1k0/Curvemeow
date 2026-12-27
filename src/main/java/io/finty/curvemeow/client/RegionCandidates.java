package io.finty.curvemeow.client;

import io.finty.curvemeow.editor.RegionPicker;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.forge.Selection;
import io.finty.curvemeow.geometry.V;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

import java.util.*;

/** One set of solved regions. A manual override lasts only while the ray hits the same region. */
final class RegionCandidates {
    private final List<Preview> options;
    private final boolean adding;
    private final List<RegionPicker.Part> parts = new ArrayList<>();
    private int nearest = -1, selected = -1;

    RegionCandidates(List<Preview> options, boolean adding) {
        this.options = List.copyOf(options);
        this.adding = adding;
        for (int i = 0; i < options.size(); i++)
            if (options.get(i).sections().isEmpty())
                for (var item : options.get(i).meshes().entrySet())
                    parts.add(
                            new RegionPicker.Part(
                                    i, Coordinates.v(item.getKey()), item.getValue()));
    }

    boolean multiple() {
        return options.size() > 1;
    }

    boolean loneFill() {
        return adding && options.size() == 1;
    }

    boolean manual() {
        return selected != nearest;
    }

    void cycle() {
        selected = (selected + 1) % options.size();
    }

    Preview hover(Minecraft mc, Camera camera, Selection box) {
        // A lone fill keeps its original two-click workflow even without a ray hit.
        return follow(loneFill() ? 0 : pick(mc, camera, box));
    }

    Preview follow(int hit) {
        if (hit != nearest) selected = nearest = hit;
        return selected < 0 ? null : options.get(selected);
    }

    private int pick(Minecraft mc, Camera camera, Selection box) {
        Vec3 start = camera.getPosition();
        V eye = Coordinates.v(start);
        V ray = Coordinates.v(camera.getLookVector()).mul(12);
        // Vanilla picking stops at the player's normal reach. Trace the entire edit ray
        // from the same camera used for the overlay, including in third person.
        var block =
                mc.level.clip(
                        new ClipContext(
                                start,
                                start.add(Coordinates.mc(ray)),
                                ClipContext.Block.OUTLINE,
                                ClipContext.Fluid.NONE,
                                mc.player));
        boolean blocked = block.getType() == HitResult.Type.BLOCK;
        if (!adding
                && (!blocked
                        || (box != null
                                ? !box.contains(block.getBlockPos())
                                : !options.get(0).meshes().containsKey(block.getBlockPos()))))
            return -1;
        // A proposed addition can be entirely in air, before the first world hit.
        double reach = ray.len();
        if (adding && blocked)
            reach = Math.min(reach, start.distanceTo(block.getLocation()) + 1e-6);
        if (mc.hitResult instanceof EntityHitResult entity) {
            double d = start.distanceTo(entity.getLocation());
            if (!adding && d < start.distanceTo(block.getLocation())) return -1;
            reach = Math.min(reach, d);
        }
        var near = new ArrayList<>(parts);
        for (int i = 0; i < options.size(); i++) {
            var preview = options.get(i);
            int choice = i;
            if (!preview.sections().isEmpty())
                preview.nearby(
                        eye,
                        14,
                        (p, m) -> near.add(new RegionPicker.Part(choice, Coordinates.v(p), m)));
        }
        return RegionPicker.nearest(near, eye, ray.mul(reach / ray.len()));
    }
}
