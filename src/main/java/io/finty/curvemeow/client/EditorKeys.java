package io.finty.curvemeow.client;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.IKeyConflictContext;

import java.util.*;

final class EditorKeys {
    static final IKeyConflictContext CONTEXT =
            new IKeyConflictContext() {
                public boolean isActive() {
                    return (Editor.INSTANCE.session.enabled()
                                    || PathDraft.held(Editor.INSTANCE.session)
                                    || VoxelTool.held(Editor.INSTANCE.session))
                            && Editor.INSTANCE.session.mc.screen == null;
                }

                public boolean conflicts(IKeyConflictContext other) {
                    return other == this;
                }
            };
    private static final Map<Integer, KeyMapping> BINDINGS = new LinkedHashMap<>();

    static void register(RegisterKeyMappingsEvent e) {
        bind(e, GLFW_KEY_LEFT, "left");
        bind(e, GLFW_KEY_RIGHT, "right");
        bind(e, GLFW_KEY_UP, "up");
        bind(e, GLFW_KEY_DOWN, "down");
        bind(e, GLFW_KEY_B, "path");
        bind(e, GLFW_KEY_P, "decal");
        bind(e, GLFW_KEY_N, "n");
        bind(e, GLFW_KEY_C, "c");
        bind(e, GLFW_KEY_TAB, "tab");
        bind(e, GLFW_KEY_ENTER, "enter");
        bind(e, GLFW_KEY_BACKSPACE, "backspace");
        bind(e, GLFW_KEY_Z, "z");
    }

    private static void bind(RegisterKeyMappingsEvent e, int code, String name) {
        var key =
                new KeyMapping(
                        "key.curvemeow." + name,
                        CONTEXT,
                        InputConstants.Type.KEYSYM,
                        code,
                        "key.categories.curvemeow");
        e.register(key);
        BINDINGS.put(code, key);
    }

    static int action(int code, int scan) {
        if (code == GLFW_KEY_ESCAPE || code == GLFW_KEY_KP_ENTER) return code;
        for (var entry : BINDINGS.entrySet())
            if (entry.getValue().matches(code, scan)) return entry.getKey();
        return GLFW_KEY_UNKNOWN;
    }

    static String label(int key) {
        return BINDINGS.get(key).getTranslatedKeyMessage().getString();
    }
}
