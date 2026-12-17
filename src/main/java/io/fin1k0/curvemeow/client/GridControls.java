package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.platform.InputConstants;

import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.item.ToolKind;

import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.*;

/** The selector and voxel brush share the same grid and shortcuts. */
final class GridControls {
    private static final IKeyConflictContext SELECTED =
            new IKeyConflictContext() {
                public boolean isActive() {
                    var s = Editor.INSTANCE.session;
                    if (VoxelTool.held(s)) return s.mc.screen == null && VoxelTool.active(s);
                    return s.enabled()
                            && s.target() != null
                            && s.mc.screen == null
                            && s.mc.player != null
                            && s.mc.player.isCreative()
                            && ToolKind.of(s.mc.player.getMainHandItem()) == ToolKind.SELECT;
                }

                public boolean conflicts(IKeyConflictContext other) {
                    return other == this
                            || other == KeyConflictContext.IN_GAME
                            || other == EditorKeys.CONTEXT;
                }
            };

    private static final KeyMapping TOGGLE = binding("grid_toggle", GLFW_KEY_G);
    private static final KeyMapping RESOLUTION = binding("grid_resolution", GLFW_KEY_R);

    private static KeyMapping binding(String name, int key) {
        return new KeyMapping(
                "key.curvemeow." + name,
                SELECTED,
                InputConstants.Type.KEYSYM,
                key,
                "key.categories.curvemeow");
    }

    static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(RESOLUTION);
    }

    static String hint() {
        return tr(
                "hud.grid_keys",
                TOGGLE.getTranslatedKeyMessage().getString(),
                toggle(ClientConfig.GRID_VISIBLE.get()),
                RESOLUTION.getTranslatedKeyMessage().getString());
    }

    static boolean input(InputConstants.Key key, int action, int mods) {
        if (action == GLFW_RELEASE) return false;
        boolean show = TOGGLE.isActiveAndMatches(key);
        if (!show && !RESOLUTION.isActiveAndMatches(key)) return false;
        if (action == GLFW_PRESS)
            Editor.INSTANCE.attempt(() -> change(show, (mods & GLFW_MOD_SHIFT) != 0));
        return true;
    }

    private static void change(boolean show, boolean reverse) {
        var editor = Editor.INSTANCE;
        var s = editor.session;
        if (s.pending() != null) return;
        if (show) ClientConfig.GRID_VISIBLE.set(!ClientConfig.GRID_VISIBLE.get());
        else {
            if (VoxelTool.held(s)) {
                VoxelTool.unlock();
                s.draft.setGrid(ClientConfig.GRID_RESOLUTION.get());
            }
            s.draft.changeGrid(reverse ? -1 : 1);
            ClientConfig.GRID_RESOLUTION.set(s.draft.grid());
            editor.tick();
        }
        ClientConfig.SPEC.save();
    }
}
