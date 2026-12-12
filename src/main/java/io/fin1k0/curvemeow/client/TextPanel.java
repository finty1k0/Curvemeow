package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Editor.*;

import io.fin1k0.curvemeow.templates.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class TextPanel extends Screen {
    private MultiLineEditBox text;
    private EditBox thickness;
    private boolean solid;
    private String migration;
    private String status = "粘贴 MPD 或 LDraw 3 / 4 行 · 裸面厚度使用定点单位";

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
                                        status =
                                                io.fin1k0.curvemeow.forge.Messages.failure(e)
                                                        .getString();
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
                        new EditBox(font, width - 76, 7, 64, 17, Component.literal("厚度")));
        thickness.setValue("0");
        addRenderableWidget(
                Button.builder(
                                Component.literal(solid ? "SOLID" : "SURFACE"),
                                b -> {
                                    solid = !solid;
                                    b.setMessage(Component.literal(solid ? "SOLID" : "SURFACE"));
                                })
                        .bounds(width - 210, 6, 78, 19)
                        .build());
        button(0, "读取剪贴板", () -> text.setValue(mc.keyboardHandler.getClipboard()));
        button(
                1,
                "导出当前形状",
                () -> {
                    String data = Mpd.template(current(), false);
                    text.setValue(data);
                    mc.keyboardHandler.setClipboard(data);
                    status = "已复制形状 MPD";
                });
        button(
                2,
                "预览导入",
                () -> {
                    apply(
                            Library.paste(
                                    text.getValue(),
                                    solid,
                                    Integer.parseInt(thickness.getValue())));
                    mc.setScreen(null);
                });
        button(
                3,
                "迁移副本",
                () -> {
                    if (!text.getValue().equals(migration)) {
                        migration = text.getValue();
                        status = "再按一次确认 · 曲面只保留网格，开放面双面碰撞，原文件不变";
                        return;
                    }
                    String migrated = Legacy.migrate(migration);
                    Mpd.read(migrated);
                    text.setValue(migrated);
                    migration = null;
                    status = "已生成 v3 文本副本，预览后再提交";
                });
        button(4, "返回", this::onClose);
        setInitialFocus(text);
    }

    @Override
    public void onClose() {
        mc.setScreen(new Panel());
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        renderBackground(g);
        super.render(g, x, y, delta);
        g.drawString(font, "CurveMeow", 10, 12, 0x76f2cf);
        g.drawString(font, "厚度 q", width - 120, 12, 0xffffff);
        g.drawString(font, font.plainSubstrByWidth(status, width - 20), 10, height - 39, 0xffcf83);
    }
}
