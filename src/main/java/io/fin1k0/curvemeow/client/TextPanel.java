package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class TextPanel extends Screen {
    private final Editor editor = Editor.INSTANCE;
    private final EditSession session = editor.session;

    private MultiLineEditBox text;
    private EditBox thickness;
    private boolean solid;
    private String migration;
    private String status = tr("text.hint");

    TextPanel() {
        super(Component.literal("CurveMeow · MPD"));
    }

    private void button(int i, String label, Runnable fn) {
        addRenderableWidget(
                Button.builder(
                                Component.literal(label),
                                b -> {
                                    try {
                                        fn.run();
                                    } catch (RuntimeException e) {
                                        status = Messages.failure(e).getString();
                                    }
                                })
                        .bounds(10 + i * (width - 18) / 5, height - 26, (width - 18) / 5 - 2, 20)
                        .build());
    }

    @Override
    protected void init() {
        String prior = text == null ? "" : text.getValue();
        text =
                addRenderableWidget(
                        new MultiLineEditBox(
                                font,
                                10,
                                31,
                                width - 20,
                                height - 75,
                                Component.literal("0 FILE main.ldr"),
                                title));
        text.setCharacterLimit(Mpd.TEMPLATE_LIMIT);
        text.setValue(prior);
        thickness =
                addRenderableWidget(
                        new EditBox(
                                font,
                                width - 76,
                                7,
                                64,
                                17,
                                Component.literal(tr("text.thickness"))));
        thickness.setValue("0");
        addRenderableWidget(
                Button.builder(
                                Messages.text(solid ? "text.solid" : "text.surface"),
                                b -> {
                                    solid = !solid;
                                    b.setMessage(
                                            Messages.text(solid ? "text.solid" : "text.surface"));
                                })
                        .bounds(width - 210, 6, 78, 19)
                        .build());
        button(0, tr("text.paste"), () -> text.setValue(session.mc.keyboardHandler.getClipboard()));
        button(
                1,
                tr("text.copy"),
                () -> {
                    String data = Mpd.template(session.current(), false);
                    text.setValue(data);
                    session.mc.keyboardHandler.setClipboard(data);
                    status = tr("text.copied");
                });
        button(
                2,
                tr("text.preview"),
                () -> {
                    if (session.hasWork())
                        throw new io.fin1k0.curvemeow.diagnostic.Problem("tool.unfinished");
                    editor.previews.apply(
                            Library.paste(
                                    text.getValue(),
                                    solid,
                                    Integer.parseInt(thickness.getValue())));
                    session.mc.setScreen(null);
                });
        button(
                3,
                tr("text.migrate"),
                () -> {
                    if (!text.getValue().equals(migration)) {
                        migration = text.getValue();
                        status = tr("text.confirm");
                        return;
                    }
                    String migrated = Legacy.migrate(migration);
                    Mpd.read(migrated);
                    text.setValue(migrated);
                    migration = null;
                    status = tr("text.migrated");
                });
        button(4, tr("text.back"), this::onClose);
        setInitialFocus(text);
    }

    @Override
    public void onClose() {
        session.mc.setScreen(new Panel());
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        renderBackground(g);
        super.render(g, x, y, delta);
        g.drawString(font, "CurveMeow", 10, 12, 0x76f2cf);
        g.drawString(font, tr("text.q"), width - 120, 12, 0xffffff);
        g.drawString(font, font.plainSubstrByWidth(status, width - 20), 10, height - 39, 0xffcf83);
    }
}
