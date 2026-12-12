package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Editor.*;

import io.fin1k0.curvemeow.editor.Draft;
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
                                        message = Objects.toString(e.getMessage(), "操作失败");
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
            message = "已有同名文件，再按一次覆盖";
            return;
        }
        confirm = "";
        message = "已保存 " + lastName + ".mpd";
    }

    protected void init() {
        left = width / 2 - 149;
        top = height / 2 - 72;
        name =
                addRenderableWidget(
                        new EditBox(font, left + 2, top + 89, 193, 18, Component.literal("模板名")));
        name.setMaxLength(48);
        name.setValue(lastName);
        btn(0, 0, "切削 CUT", () -> mode(Draft.Mode.CUT));
        btn(1, 0, "补料 ADD", () -> mode(Draft.Mode.ADD));
        btn(2, 0, "开放面 SHEET", () -> mode(Draft.Mode.SHEET));
        btn(
                0,
                1,
                draft.corners == 3 ? "三角面" : "四边面",
                () -> {
                    if (!draft.points.isEmpty()) throw new IllegalArgumentException("请先撤回当前点列");
                    draft.corners = 7 - draft.corners;
                    rebuildWidgets();
                });
        btn(
                1,
                1,
                draft.curved ? "二次曲面" : "平面",
                () -> {
                    draft.toggleCurve();
                    rebuildWidgets();
                });
        btn(
                2,
                1,
                draft.multi() ? "跨格 ✓" : "单格",
                () -> {
                    if (!draft.points.isEmpty() || !draft.faces.isEmpty())
                        throw new IllegalArgumentException("先清空草稿");
                    reset();
                    draft.across = !draft.across;
                    if (draft.across) draft.curved = true;
                    rebuildWidgets();
                });
        btn(
                0,
                2,
                "网格 1/" + draft.grid,
                () -> {
                    draft.changeGrid(1);
                    rebuildWidgets();
                });
        btn(
                1,
                2,
                "贴面 " + (draft.project ? "开" : "关"),
                () -> {
                    draft.project = !draft.project;
                    rebuildWidgets();
                });
        btn(
                2,
                2,
                "重组 / 编辑源面",
                () -> {
                    reopen();
                    enter();
                });
        btn(0, 3, "文本 / 剪贴板", () -> mc.setScreen(new TextPanel()));
        btn(
                1,
                3,
                "预置斜坡",
                () -> {
                    var patch =
                            io.fin1k0.curvemeow.geometry.Form.patch(
                                    List.of(
                                            io.fin1k0.curvemeow.geometry.Face.of(
                                                    List.of(
                                                            io.fin1k0.curvemeow.geometry.V.ZERO,
                                                            io.fin1k0.curvemeow.geometry.V.Z,
                                                            io.fin1k0.curvemeow.geometry.V.ONE,
                                                            new io.fin1k0.curvemeow.geometry.V(
                                                                    1, 1, 0)),
                                                    false)));
                    var step =
                            new Design.Step(
                                    false, patch, new io.fin1k0.curvemeow.geometry.V(.25, .75, .5));
                    apply(new Mpd.Template(Design.CUBE.replay(List.of(step)), true));
                    enter();
                });
        btn(
                2,
                3,
                "恢复完整方块",
                () -> {
                    restore();
                    enter();
                });
        btn(
                2,
                4,
                "下一模板 ›",
                () -> {
                    var names = library.list();
                    if (names.isEmpty()) throw new IllegalArgumentException("尚未保存模板");
                    lastName = names.get((names.indexOf(lastName) + 1) % names.size());
                    name.setValue(lastName);
                });
        btn(0, 5, "保存切法", () -> save(true));
        btn(1, 5, "保存形状", () -> save(false));
        btn(
                2,
                5,
                "应用模板",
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
                "旋转 " + (rotation + 1) + "/24",
                () -> {
                    rotation = (rotation + 1) % 24;
                    rebuildWidgets();
                });
        btn(
                1,
                6,
                "镜像 " + (mirror ? "开" : "关"),
                () -> {
                    mirror = !mirror;
                    rebuildWidgets();
                });
        btn(
                2,
                6,
                "撤销上次提交",
                () -> {
                    send(true);
                    enter();
                });
        btn(
                0,
                7,
                "退出工具",
                () -> {
                    stop();
                    enter();
                });
        btn(
                1,
                7,
                "清空草稿",
                () -> {
                    reset();
                    enter();
                });
        btn(2, 7, "继续编辑", this::enter);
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
        g.drawString(font, "CurveMeow   /   " + draft.mode, left, top - 24, 0x76f2cf);
        g.drawString(font, "右键选点 / 确认面    N 插值点    Tab 预览    Enter 提交", left, top - 12, 0xccdee6);
        super.render(g, x, y, delta);
        g.drawString(
                font,
                font.plainSubstrByWidth(message.isEmpty() ? "模板按名称保存 · 应用前可预览" : message, 296),
                left,
                top + 180,
                0xffcf83);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
