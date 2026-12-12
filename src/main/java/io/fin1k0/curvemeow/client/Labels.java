package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.editor.Draft;

import net.minecraft.client.resources.language.I18n;

final class Labels {
    private Labels() {}

    static String tr(String key, Object... args) {
        return I18n.get("curvemeow." + key, args);
    }

    static String toggle(boolean value) {
        return tr(value ? "state.on" : "state.off");
    }

    static String modeName(Draft.Mode mode) {
        return switch (mode) {
            case CUT -> tr("mode.cut");
            case ADD -> tr("mode.add");
            case SHEET -> tr("mode.sheet");
        };
    }
}
