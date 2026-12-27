package io.finty.curvemeow.client;

import static io.finty.curvemeow.client.EditorKeys.label;
import static io.finty.curvemeow.client.Labels.tr;

import static org.lwjgl.glfw.GLFW.*;

import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.item.ToolKind;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

final class EditorHud {
    private static String xyz(V p) {
        return String.format(Locale.ROOT, "%.4f  %.4f  %.4f", p.x(), p.y(), p.z());
    }

    private static String axis(V v) {
        return (v.dot(V.ONE) > 0 ? "+" : "-") + (v.x() != 0 ? "X" : v.y() != 0 ? "Y" : "Z");
    }

    static void draw(GuiGraphics gui, EditorView view, boolean stale) {
        var lines = new ArrayList<String>();
        var path = view.path();
        if (path != null) {
            var profile = path.profile();
            lines.add(
                    profile.shape() == io.finty.curvemeow.forge.PathSelection.Shape.TUBE
                            ? tr("path.pipe", profile.radius())
                            : tr(
                                    "path.widths",
                                    profile.left(),
                                    profile.right(),
                                    profile.above(),
                                    profile.below()));
            if (path.selected() >= 0)
                lines.add(
                        tr(
                                "path.node",
                                path.selected() + 1,
                                path.points().size(),
                                path.points().get(path.selected()).toShortString()));
            if (path.confirmed() != null)
                lines.add(
                        tr(
                                "path.summary",
                                path.confirmed().sections().volume(),
                                path.confirmed().sections().count()));
            else if (!path.waiting()) {
                lines.add(tr("path.pick", label(GLFW_KEY_N), label(GLFW_KEY_B)));
                lines.add(tr("path.confirm", label(GLFW_KEY_ENTER), label(GLFW_KEY_BACKSPACE)));
            } else lines.add(tr("hud.wait"));
            if (view.volume() == null) {
                drawHud(gui, lines);
                return;
            }
        }
        if (view.firstCorner() != null) {
            lines.add(tr("hud.corner_position", view.firstCorner().toShortString()));
            if (view.hover() != null) {
                V d = Coordinates.v(view.hover()).minus(Coordinates.v(view.firstCorner()));
                int x = 1 + (int) Math.abs(d.x()),
                        y = 1 + (int) Math.abs(d.y()),
                        z = 1 + (int) Math.abs(d.z());
                lines.add(tr("hud.volume", x, y, z, (long) x * y * z));
            }
            lines.add(tr("hud.first_corner"));
            lines.add(tr("hud.single_corner"));
            drawHud(gui, lines);
            return;
        }
        if (view.target() == null) return;
        var kind = view.tool();
        var draft = view.draft();
        var preview = view.preview();
        boolean adding = kind == ToolKind.ADD || kind != ToolKind.CUT && draft.adding();
        String mode =
                view.paint() != null
                        ? tr(view.paint().mode().key)
                        : tr(adding ? "mode.add" : "mode.cut");
        lines.add(
                (path == null
                                ? view.target().toShortString()
                                : tr("path.start", path.points().get(0).toShortString()))
                        + "    "
                        + tr("hud.grid", draft.grid())
                        + "    "
                        + mode);
        if (view.volume() != null) {
            V size = draft.extent();
            if (path == null)
                lines.add(
                        tr(
                                "hud.volume",
                                (int) size.x(),
                                (int) size.y(),
                                (int) size.z(),
                                (long) size.x() * (long) size.y() * (long) size.z()));
            if (view.volume().waiting())
                lines.add(tr("hud.sections", view.volume().scanned(), view.volume().sections()));
            if (stale) lines.add(tr("edit.volume_stale"));
        }
        if (view.paint() != null) {
            var paint = view.paint();
            if (!paint.material().isEmpty()) lines.add(paint.material());
            lines.add(
                    paint.mode() == DecalDraft.Mode.POLYGON
                            ? tr("decal.points", paint.points().size())
                            : tr("decal.pick"));
            lines.add(
                    view.pending()
                            ? tr("hud.wait")
                            : tr("decal.keys", label(GLFW_KEY_ENTER), label(GLFW_KEY_BACKSPACE)));
            drawHud(gui, lines);
            return;
        }
        if (kind == ToolKind.SELECT) {
            lines.add(tr("decal.open", label(GLFW_KEY_P)));
            lines.add(path == null ? tr("hud.second_corner") : tr("path.edit", label(GLFW_KEY_B)));
            lines.add(GridControls.hint());
        }
        if (preview != null) {
            lines.add(preview.label().getString());
            if (kind == ToolKind.CUT && preview.removal())
                lines.add(tr(view.manual() ? "tool.manual_cut" : "tool.live_cut"));
            else if (kind == ToolKind.ADD && !preview.removal())
                lines.add(
                        tr(
                                view.awaitingConfirmation()
                                        ? "tool.confirm"
                                        : view.manual() ? "tool.manual_add" : "tool.live_add"));
            else lines.add(tr("hud.preview", label(GLFW_KEY_TAB), label(GLFW_KEY_ENTER)));
        } else if ((kind == ToolKind.CUT || kind == ToolKind.ADD)
                && (!draft.faces().isEmpty() || draft.active() != null)) {
            lines.add(tr(kind == ToolKind.ADD ? "tool.aim_add" : "tool.aim_cut"));
        } else {
            if (kind == ToolKind.TRIANGLE || kind == ToolKind.QUAD) {
                int corners =
                        draft.points().isEmpty()
                                ? (kind == ToolKind.TRIANGLE ? 3 : 4)
                                : draft.corners();
                lines.add(
                        (corners == 3 ? "TRI" : "QUAD")
                                + (draft.curved() ? (corners == 3 ? 6 : 9) : corners)
                                + "    "
                                + (draft.cursor() == null ? "—" : xyz(draft.cursor())));
                String lockLabel =
                        draft.axes() != null
                                ? tr(
                                        "hud.lock",
                                        axis(draft.axes().get(0)),
                                        axis(draft.axes().get(1)),
                                        axis(draft.axes().get(2)))
                                : tr("hud.free");
                lines.add(
                        tr(
                                "hud.points",
                                lockLabel,
                                draft.faces().size(),
                                draft.points().size(),
                                corners));
                lines.add(
                        draft.active() != null
                                ? tr("hud.node", label(GLFW_KEY_N), label(GLFW_KEY_C))
                                : tr("hud.pick", label(GLFW_KEY_TAB)));
            } else if (kind != null) lines.add(tr("tool.ready"));
        }
        lines.add(!view.pending() ? tr("tool.more", label(GLFW_KEY_Z)) : tr("hud.wait"));
        drawHud(gui, lines);
    }

    static void drawHud(GuiGraphics gui, List<String> lines) {
        var font = Minecraft.getInstance().font;
        int y = 8;
        for (String line : lines) {
            gui.fill(6, y - 2, 16 + font.width(line), y + 10, 0xb0111b25);
            gui.drawString(font, line, 11, y, y == 8 ? 0x77efd6 : 0xffffff);
            y += 12;
        }
    }
}
