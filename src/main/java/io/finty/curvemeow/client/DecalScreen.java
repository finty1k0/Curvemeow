package io.finty.curvemeow.client;

import static org.lwjgl.glfw.GLFW.*;

import io.finty.curvemeow.decoration.Decal;
import io.finty.curvemeow.forge.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/** Configure a brush without mutating the world or the current selection. */
final class DecalScreen extends Screen {
    private static String previous = "#FFFFFF";
    private final EditSession session;
    private EditBox material;
    private String error = "";

    DecalScreen(EditSession session) {
        super(Messages.text("decal.title"));
        this.session = session;
    }

    @Override
    protected void init() {
        int x = width / 2 - 141, y = height / 2;
        String text = material == null ? previous : material.getValue();
        material =
                addRenderableWidget(
                        new EditBox(font, x, y - 18, 282, 20, Messages.text("decal.hint")));
        material.setMaxLength(256);
        material.setValue(text);
        material.setHighlightPos(0);
        setInitialFocus(material);
        for (var mode : DecalDraft.Mode.values())
            addRenderableWidget(
                    Button.builder(Messages.text(mode.key), b -> choose(mode))
                            .bounds(x + mode.ordinal() * 96, y + 14, 90, 20)
                            .build());
    }

    private void choose(DecalDraft.Mode mode) {
        try {
            String id = "";
            if (mode != DecalDraft.Mode.ERASE) {
                id = material.getValue().strip();
                if (!id.startsWith("#") && !id.contains(":")) id = "minecraft:" + id;
                id = new Decal.Style(id, List.of()).material();
                if (!id.startsWith("#")) Materials.decalBlock(id);
                previous = id;
            }
            if (session.target() == null || !session.enabled())
                throw new io.finty.curvemeow.diagnostic.Problem("draft.aim");
            if (session.volume() != null) session.volume().startScan();
            session.paint = new DecalDraft(mode, id);
            onClose();
        } catch (RuntimeException e) {
            error = Messages.failure(e).getString();
        }
    }

    @Override
    public void tick() {
        material.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
            choose(DecalDraft.Mode.FACE);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics gui, int x, int y, float partial) {
        renderBackground(gui);
        int cx = width / 2, cy = height / 2;
        gui.fill(cx - 150, cy - 68, cx + 150, cy + 60, 0xf018252f);
        gui.drawCenteredString(font, title, cx, cy - 57, 0x77efd6);
        gui.drawCenteredString(font, Messages.text("decal.hint"), cx, cy - 37, 0xd3e2eb);
        super.render(gui, x, y, partial);
        String value = material.getValue().strip();
        if (value.matches("#[0-9a-fA-F]{6}"))
            gui.fill(
                    cx + 122,
                    cy - 14,
                    cx + 135,
                    cy - 2,
                    0xff000000 | Integer.parseInt(value.substring(1), 16));
        gui.drawCenteredString(
                font,
                error.isEmpty() ? Labels.tr("decal.help") : error,
                cx,
                cy + 42,
                error.isEmpty() ? 0xb4c5d0 : 0xff897d);
    }
}
