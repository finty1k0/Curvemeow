package io.finty.curvemeow.client;

import static org.lwjgl.glfw.GLFW.*;

import com.mojang.blaze3d.platform.InputConstants;

public final class EditorInput {
    private static final Editor editor = Editor.INSTANCE;
    private static final EditSession session = editor.session;

    private static boolean key(int key, int action, int mods) {
        if (!session.enabled() || session.mc.screen != null || action == GLFW_RELEASE) return false;
        if (session.pending() != null
                && session.volume() != null
                && session.volume().incremental()
                && key == GLFW_KEY_ESCAPE) {
            if (action == GLFW_PRESS)
                io.finty.curvemeow.sync.Wire.send(
                        new io.finty.curvemeow.sync.Wire.Request(
                                session.pending(),
                                io.finty.curvemeow.forge.WorldQueries.dim(session.mc.level),
                                io.finty.curvemeow.sync.Action.CANCEL_VOLUME,
                                java.util.List.of(),
                                ""));
            return true;
        }
        if (key == GLFW_KEY_ESCAPE
                && session.volume() != null
                && session.volume().waiting()
                && session.pending() == null) {
            if (action == GLFW_PRESS) editor.stop();
            return true;
        }
        if (session.firstCorner() != null) {
            if (key != GLFW_KEY_ESCAPE) return false;
            editor.stop();
            return true;
        }
        if (key == GLFW_KEY_P && session.target() != null) {
            if (action == GLFW_PRESS && session.pending() == null)
                editor.attempt(
                        () -> {
                            if (session.hasWork()
                                    && (session.paint == null || session.paint.started()))
                                throw new io.finty.curvemeow.diagnostic.Problem("tool.unfinished");
                            session.mc.setScreen(new DecalScreen(session));
                        });
            return true;
        }
        if (session.paint != null) {
            if (key == GLFW_KEY_UNKNOWN || key == GLFW_KEY_Z && (mods & GLFW_MOD_CONTROL) == 0)
                return false;
            if (action == GLFW_PRESS && session.pending() == null)
                editor.attempt(
                        () -> {
                            switch (key) {
                                case GLFW_KEY_ESCAPE -> session.paint = null;
                                case GLFW_KEY_ENTER, GLFW_KEY_KP_ENTER -> DecalTool.commit(session);
                                case GLFW_KEY_BACKSPACE, GLFW_KEY_Z -> DecalTool.back(session);
                            }
                        });
            return true;
        }
        boolean shift = (mods & GLFW_MOD_SHIFT) != 0;
        if (key == GLFW_KEY_Z && (mods & GLFW_MOD_CONTROL) != 0) {
            if (action == GLFW_PRESS) editor.attempt(editor::undo);
            return true;
        }
        if (editor.focus.held()
                && (session.draft.active() != null || !session.draft.faces().isEmpty())
                && (key == GLFW_KEY_TAB || key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER)) {
            if (action == GLFW_PRESS) editor.attempt(() -> editor.useRegion(key == GLFW_KEY_TAB));
            return true;
        }
        Runnable fn =
                switch (key) {
                    case GLFW_KEY_ESCAPE -> editor::escape;
                    case GLFW_KEY_ENTER, GLFW_KEY_KP_ENTER -> () -> editor.send(false);
                    case GLFW_KEY_TAB -> editor.previews::cycle;
                    case GLFW_KEY_BACKSPACE -> editor::back;
                    case GLFW_KEY_N -> session.draft::selectNode;
                    case GLFW_KEY_C -> session.draft::toggleCurve;
                    case GLFW_KEY_LEFT, GLFW_KEY_RIGHT ->
                            () -> CursorTargeting.move(session, 0, key == GLFW_KEY_LEFT ? -1 : 1);
                    case GLFW_KEY_UP, GLFW_KEY_DOWN ->
                            () ->
                                    CursorTargeting.move(
                                            session, shift ? 2 : 1, key == GLFW_KEY_DOWN ? -1 : 1);
                    default -> null;
                };
        if (fn == null) return false;
        if (action == GLFW_REPEAT && !(key >= GLFW_KEY_RIGHT && key <= GLFW_KEY_UP)) return true;
        if (session.preview() != null
                && key != GLFW_KEY_TAB
                && key != GLFW_KEY_ENTER
                && key != GLFW_KEY_KP_ENTER
                && key != GLFW_KEY_ESCAPE
                && key != GLFW_KEY_BACKSPACE) return true;
        editor.attempt(fn);
        return true;
    }

    public static boolean intercept(int key, int scan, int action, int mods) {
        if (session.mc.screen != null) return false;
        int mapped = EditorKeys.action(key, scan);
        if (mapped == GLFW_KEY_B && PathDraft.held(session) && (mods & GLFW_MOD_CONTROL) == 0) {
            if (action == GLFW_PRESS) editor.attempt(() -> PathDraft.configure(session));
            return action != GLFW_RELEASE;
        }
        if (session.path != null) {
            if (action != GLFW_PRESS) return false;
            try {
                return session.path.key(mapped, mods);
            } catch (RuntimeException e) {
                editor.say(io.finty.curvemeow.forge.Messages.failure(e).getString());
                return true;
            }
        }
        boolean voxel = VoxelTool.active(session);
        if (!session.enabled() && !voxel) return false;
        if (key != GLFW_KEY_ESCAPE
                && GridControls.input(InputConstants.getKey(key, scan), action, mods)) return true;
        if (voxel) return VoxelTool.key(editor, EditorKeys.action(key, scan), action, mods);
        return key(EditorKeys.action(key, scan), action, mods);
    }
}
