package io.fin1k0.curvemeow.client;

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
    private final Editor editor = Editor.INSTANCE;
    private final EditSession session = editor.session;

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
        session.mc.setScreen(null);
    }

    private void save(boolean recipe) throws Exception {
        String id = lastName + recipe;
        try {
            library.save(lastName, session.current(), recipe, id.equals(confirm));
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
        top = height / 2 - 55;
        name =
                addRenderableWidget(
                        new EditBox(
                                font,
                                left + 2,
                                top + 45,
                                193,
                                18,
                                Component.literal(tr("panel.name"))));
        name.setMaxLength(48);
        name.setValue(lastName);
        btn(
                0,
                0,
                tr("panel.multi_toggle", toggle(session.draft.multi())),
                () -> {
                    session.toggleAcross();
                    rebuildWidgets();
                });
        btn(
                1,
                0,
                tr("panel.project", toggle(session.draft.project)),
                () -> {
                    session.draft.project = !session.draft.project;
                    rebuildWidgets();
                });
        btn(
                2,
                0,
                tr("panel.sheet_toggle", toggle(session.draft.mode == Draft.Mode.SHEET)),
                () -> {
                    session.cancelPreview();
                    session.draft.mode =
                            session.draft.mode == Draft.Mode.SHEET
                                    ? Draft.Mode.CUT
                                    : Draft.Mode.SHEET;
                    rebuildWidgets();
                });
        btn(0, 1, tr("panel.text"), () -> session.mc.setScreen(new TextPanel()));
        btn(
                1,
                1,
                tr("panel.reopen"),
                () -> {
                    editor.reopen();
                    enter();
                });
        btn(
                2,
                1,
                tr("panel.ramp"),
                () -> {
                    if (session.hasWork()) throw new Problem("tool.unfinished");
                    var patch =
                            Form.patch(
                                    List.of(
                                            Face.of(
                                                    List.of(V.ZERO, V.Z, V.ONE, new V(1, 1, 0)),
                                                    false)));
                    var step = new Design.Step(false, patch, new V(.25, .75, .5));
                    editor.previews.apply(
                            new Mpd.Template(Design.CUBE.replay(List.of(step)), true));
                    enter();
                });
        btn(
                2,
                2,
                tr("panel.next"),
                () -> {
                    var names = library.list();
                    if (names.isEmpty()) throw new Problem("panel.no_templates");
                    lastName = names.get((names.indexOf(lastName) + 1) % names.size());
                    name.setValue(lastName);
                });
        btn(0, 3, tr("panel.recipe"), () -> save(true));
        btn(1, 3, tr("panel.shape"), () -> save(false));
        btn(
                2,
                3,
                tr("panel.apply"),
                () -> {
                    if (session.hasWork()) throw new Problem("tool.unfinished");
                    var t = library.load(lastName);
                    editor.previews.apply(
                            new Mpd.Template(
                                    new Transform(rotation, mirror).apply(t.design()), t.recipe()));
                    enter();
                });
        btn(
                0,
                4,
                tr("panel.rotation", rotation + 1),
                () -> {
                    rotation = (rotation + 1) % 24;
                    rebuildWidgets();
                });
        btn(
                1,
                4,
                tr("panel.mirror", toggle(mirror)),
                () -> {
                    mirror = !mirror;
                    rebuildWidgets();
                });
        btn(2, 4, tr("panel.resume"), this::enter);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        renderBackground(g);
        g.fill(left - 6, top - 21, left + 304, top + 131, 0xea101d26);
        g.drawString(font, tr("panel.advanced"), left, top - 15, 0x76f2cf);
        super.render(g, x, y, delta);
        g.drawString(
                font,
                font.plainSubstrByWidth(message.isEmpty() ? tr("panel.files") : message, 296),
                left,
                top + 115,
                0xffcf83);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
