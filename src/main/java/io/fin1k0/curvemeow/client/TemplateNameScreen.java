package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.tr;

import static org.lwjgl.glfw.GLFW.*;

import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.item.TemplateData;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/** Only Confirm sends the save request. Closing the screen always leaves the old item alone. */
final class TemplateNameScreen extends Screen {
    private final ItemStack original;
    private final int steps, decals;
    private final Consumer<String> save;
    private EditBox field;
    private Button confirm;
    private String error = "";
    private int left, top, span;

    TemplateNameScreen(ItemStack original, int steps, int decals, Consumer<String> save) {
        super(Messages.text(TemplateData.filled(original) ? "tool.replace" : "tool.title"));
        this.original = original;
        this.steps = steps;
        this.decals = decals;
        this.save = save;
    }

    @Override
    protected void init() {
        boolean first = field == null;
        String value = first ? TemplateData.name(original) : field.getValue();
        span = Math.min(360, width - 44);
        left = (width - span) / 2;
        top = height / 2 - 10;
        field =
                addRenderableWidget(
                        new EditBox(
                                font,
                                left + 7,
                                top + 7,
                                span - 14,
                                14,
                                Messages.text("tool.hint")));
        field.setMaxLength(TemplateData.NAME_LIMIT);
        field.setBordered(false);
        field.setTextColor(0xfff3fafc);
        field.setHint(
                Messages.text("tool.hint").copy().withStyle(style -> style.withColor(0xc2ccd4)));
        confirm =
                addRenderableWidget(
                        Button.builder(Messages.text("tool.confirm_name"), b -> submit())
                                .bounds(width / 2 - 75, top + 40, 150, 20)
                                .build());
        field.setResponder(
                text -> {
                    confirm.active = TemplateData.validName(text.strip());
                    error = "";
                });
        field.setValue(value);
        confirm.active = TemplateData.validName(value.strip());
        if (first && !value.isEmpty()) field.setHighlightPos(0);
        setInitialFocus(field);
    }

    private void submit() {
        if (!confirm.active) return;
        try {
            save.accept(field.getValue().strip());
            confirm.active = false;
            onClose();
        } catch (RuntimeException e) {
            error = Messages.failure(e).getString();
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void tick() {
        field.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void centered(GuiGraphics g, String text, int y, int color) {
        String visible = font.plainSubstrByWidth(text, width - 24);
        g.drawString(font, visible, (width - font.width(visible)) / 2, y, color, false);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        g.fillGradient(0, 0, width, height, 0xffe7eaee, 0xffcdd3d9);
        g.renderItem(original, width / 2 - 8, top - 51);
        centered(g, title.getString(), top - 30, 0xff192535);
        centered(g, tr("tool.steps", steps, decals), top - 16, 0xff455467);
        g.fill(
                left - 1,
                top - 1,
                left + span + 1,
                top + 23,
                field.isFocused() ? 0xff187876 : 0xff7b858e);
        g.fill(left, top, left + span, top + 22, 0xff263540);
        g.fill(left, top + 21, left + span, top + 22, 0xff56cfc4);
        if (!error.isEmpty()) centered(g, error, top + 27, 0xff9a2536);
        else if (TemplateData.filled(original))
            centered(g, tr("tool.replace_hint", TemplateData.name(original)), top + 27, 0xff654634);
        super.render(g, x, y, delta);
    }
}
