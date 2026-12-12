package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Editor.*;
import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.FileAlreadyExistsException;
import java.util.*;

final class Panel extends Screen {
    private static final Library library = new Library(FMLPaths.CONFIGDIR.get());
    private static String lastName = "ramp";
    private static int rotation;
    private static boolean mirror;
    private EditBox name;
    private String confirm = "", message = "";
    private int left, top;

    Panel() {
        super(Component.literal("CurveMeow"));
    }

    @FunctionalInterface
    interface Task {
        void run() throws Exception;
    }

    private void btn(int col, int row, String text, Task fn) {
        addRenderableWidget(
                Button.builder(
                                Component.literal(text),
                                b -> {
                                    try {
                                        message = "";
                                        lastName = name.getValue().strip();
                                        fn.run();
                                    } catch (Exception e) {
                                        message = Messages.failure(e).getString();
                                    }
                                })
                        .bounds(left + col * 100, top + row * 22, 98, 20)
                        .build());
    }

    private void enter() {
        mc.setScreen(null);
    }

    private void save(boolean recipe) throws Exception {
        String id = lastName + recipe;
        try {
            library.save(lastName, current(), recipe, id.equals(confirm));
        } catch (FileAlreadyExistsException e) {
            confirm = id;
            message = tr("panel.overwrite");
            return;
        }
        confirm = "";
        message = tr("panel.saved", lastName);
    }

    protected void init() {
        left = width / 2 - 149;
        top = height / 2 - 72;
        name =
                addRenderableWidget(
                        new EditBox(
                                font,
                                left + 2,
                                top + 89,
                                193,
                                18,
                                Component.literal(tr("panel.name"))));
        name.setMaxLength(48);
        name.setValue(lastName);
        btn(0, 0, tr("mode.cut"), () -> mode(Draft.Mode.CUT));
        btn(1, 0, tr("mode.add"), () -> mode(Draft.Mode.ADD));
        btn(2, 0, tr("mode.sheet"), () -> mode(Draft.Mode.SHEET));
        btn(
                0,
                1,
                draft.corners == 3 ? tr("panel.triangle") : tr("panel.quad"),
                () -> {
                    if (!draft.points.isEmpty()) throw new Problem("panel.points");
                    draft.corners = 7 - draft.corners;
                    rebuildWidgets();
                });
        btn(
                1,
                1,
                draft.curved ? tr("panel.curve") : tr("panel.flat"),
                () -> {
                    draft.toggleCurve();
                    rebuildWidgets();
                });
        btn(
                2,
                1,
                draft.multi() ? tr("panel.multi") : tr("panel.single"),
                () -> {
                    if (!draft.points.isEmpty() || !draft.faces.isEmpty())
                        throw new Problem("panel.empty");
                    reset();
                    draft.across = !draft.across;
                    if (draft.across) draft.curved = true;
                    rebuildWidgets();
                });
        btn(
                0,
                2,
                tr("panel.grid", draft.grid),
                () -> {
                    draft.changeGrid(1);
                    rebuildWidgets();
                });
        btn(
                1,
                2,
                tr("panel.project", toggle(draft.project)),
                () -> {
                    draft.project = !draft.project;
                    rebuildWidgets();
                });
        btn(
                2,
                2,
                tr("panel.reopen"),
                () -> {
                    reopen();
                    enter();
                });
        btn(0, 3, tr("panel.text"), () -> mc.setScreen(new TextPanel()));
        btn(
                1,
                3,
                tr("panel.ramp"),
                () -> {
                    var patch =
                            Form.patch(
                                    List.of(
                                            Face.of(
                                                    List.of(V.ZERO, V.Z, V.ONE, new V(1, 1, 0)),
                                                    false)));
                    var step = new Design.Step(false, patch, new V(.25, .75, .5));
                    apply(new Mpd.Template(Design.CUBE.replay(List.of(step)), true));
                    enter();
                });
        btn(
                2,
                3,
                tr("panel.restore"),
                () -> {
                    restore();
                    enter();
                });
        btn(
                2,
                4,
                tr("panel.next"),
                () -> {
                    var names = library.list();
                    if (names.isEmpty()) throw new Problem("panel.no_templates");
                    lastName = names.get((names.indexOf(lastName) + 1) % names.size());
                    name.setValue(lastName);
                });
        btn(0, 5, tr("panel.recipe"), () -> save(true));
        btn(1, 5, tr("panel.shape"), () -> save(false));
        btn(
                2,
                5,
                tr("panel.apply"),
                () -> {
                    var t = library.load(lastName);
                    apply(
                            new Mpd.Template(
                                    new Transform(rotation, mirror).apply(t.design()), t.recipe()));
                    enter();
                });
        btn(
                0,
                6,
                tr("panel.rotation", rotation + 1),
                () -> {
                    rotation = (rotation + 1) % 24;
                    rebuildWidgets();
                });
        btn(
                1,
                6,
                tr("panel.mirror", toggle(mirror)),
                () -> {
                    mirror = !mirror;
                    rebuildWidgets();
                });
        btn(
                2,
                6,
                tr("panel.undo"),
                () -> {
                    send(true);
                    enter();
                });
        btn(
                0,
                7,
                tr("panel.exit"),
                () -> {
                    stop();
                    enter();
                });
        btn(
                1,
                7,
                tr("panel.clear"),
                () -> {
                    reset();
                    enter();
                });
        btn(2, 7, tr("panel.resume"), this::enter);
    }

    private void mode(Draft.Mode mode) {
        if (draft.mode != mode) {
            reset();
            draft.mode = mode;
        }
        enter();
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        renderBackground(g);
        g.fill(left - 6, top - 30, left + 304, top + 195, 0xcb0b1920);
        g.drawString(font, "CurveMeow   /   " + modeName(draft.mode), left, top - 24, 0x76f2cf);
        g.drawString(
                font,
                tr(
                        "panel.keys",
                        EditorKeys.label(GLFW_KEY_N),
                        EditorKeys.label(GLFW_KEY_TAB),
                        EditorKeys.label(GLFW_KEY_ENTER)),
                left,
                top - 12,
                0xccdee6);
        super.render(g, x, y, delta);
        g.drawString(
                font,
                font.plainSubstrByWidth(message.isEmpty() ? tr("panel.info") : message, 296),
                left,
                top + 180,
                0xffcf83);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
