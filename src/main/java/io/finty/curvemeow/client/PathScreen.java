package io.finty.curvemeow.client;

import io.finty.curvemeow.forge.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;

import java.util.*;

final class PathScreen extends Screen {
    private final EditSession session;
    private final List<BlockPos> nodes;
    private final String[] keys = {
        "path.left", "path.right", "path.above", "path.below", "path.radius"
    };
    private final EditBox[] values = new EditBox[5];
    private final String[] initial = {"2", "2", "2", "0", "2"};
    private String error = "";

    PathScreen(EditSession s) {
        super(Messages.text("path.title"));
        session = s;
        var current = s.path == null ? null : s.path.view();
        nodes =
                current != null
                        ? current.points()
                        : s.firstCorner() == null ? List.of() : List.of(s.firstCorner());
        if (current != null) {
            var p = current.profile();
            if (p.shape() == PathSelection.Shape.TUBE) initial[4] = Double.toString(p.radius());
            else {
                initial[0] = "" + p.left();
                initial[1] = "" + p.right();
                initial[2] = "" + p.above();
                initial[3] = "" + p.below();
            }
        }
    }

    protected void init() {
        int x = width / 2, y = height / 2;
        for (int i = 0; i < 5; i++) {
            var text = values[i] == null ? initial[i] : values[i].getValue();
            var field = new EditBox(font, x + 15, y - 58 + i * 22, 90, 18, Messages.text(keys[i]));
            field.setMaxLength(10);
            field.setValue(text);
            values[i] = addRenderableWidget(field);
        }
        var modes = List.of("path.box", "path.column", "path.tube");
        for (int i = 0; i < 3; i++) {
            int mode = i;
            addRenderableWidget(
                    Button.builder(Messages.text(modes.get(i)), b -> apply(mode))
                            .bounds(x - 140 + 95 * i, y + 58, 90, 20)
                            .build());
        }
    }

    private int number(int i) {
        return Integer.parseInt(values[i].getValue().strip());
    }

    private void apply(int mode) {
        try {
            if (mode == 0) session.stop();
            else {
                var p =
                        mode == 1
                                ? PathSelection.Profile.column(
                                        number(0), number(1), number(2), number(3))
                                : PathSelection.Profile.tube(
                                        Double.parseDouble(values[4].getValue().strip()));
                session.beginPath(new PathDraft(session, p, nodes));
            }
            onClose();
        } catch (IllegalArgumentException e) {
            error = Messages.text("path.invalid").getString();
        }
    }

    public boolean isPauseScreen() {
        return false;
    }

    public void render(GuiGraphics gui, int mx, int my, float partial) {
        renderBackground(gui);
        int x = width / 2, y = height / 2;
        gui.fill(x - 148, y - 100, x + 148, y + 99, 0xf018252f);
        gui.drawCenteredString(font, title, x, y - 91, 0x77efd6);
        gui.drawCenteredString(font, Messages.text("path.units"), x, y - 76, 0xd3e2eb);
        for (int i = 0; i < 5; i++)
            gui.drawString(
                    font,
                    Messages.text(keys[i]),
                    x - 105,
                    y - 53 + i * 22,
                    i == 4 ? 0xffd178 : 0xffffff);
        super.render(gui, mx, my, partial);
        gui.drawCenteredString(font, error, x, y + 84, 0xff9085);
    }
}
