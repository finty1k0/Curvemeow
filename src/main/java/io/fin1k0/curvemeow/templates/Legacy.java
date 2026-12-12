package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.diagnostic.Problem;

import java.util.*;

/** Explicit import only. Preserve baked geometry and never modify the input file. */
public final class Legacy {
    private static String rescale(String value) {
        return Long.toString(Math.multiplyExact(Long.parseLong(value), 256L));
    }

    public static String migrate(String input) {
        boolean legacy = false, scale = false;
        StringBuilder result = new StringBuilder();
        for (String raw : input.lines().toList()) {
            String s = raw.strip();
            if (s.isEmpty()) continue;
            String[] t = s.split("\\s+");
            if (s.startsWith(Mpd.META)) {
                switch (t[2]) {
                    case "VERSION" -> {
                        if (!t[3].equals("1") && !t[3].equals("2"))
                            throw new Problem("template.version");
                        legacy = true;
                        t[3] = "3";
                    }
                    case "SCALE" -> {
                        if (!t[3].equals("4096")) throw new Problem("template.scale");
                        scale = true;
                        t[3] = "1048576";
                    }
                    case "SHAPE" -> {
                        if (t[3].equals("SOLID") && t[4].equals("VOXEL16")) t[4] = "AUTO";
                        else if (t[3].equals("SURFACE") && t[4].equals("NONE")) t[4] = "SHEET 0";
                        else if (t[4].equals("SHEET")) t[5] = rescale(t[5]);
                    }
                    case "STEP" -> {
                        for (int i = 7; i <= 9; i++) t[i] = rescale(t[i]);
                    }
                        // Cubic definitions cannot be recovered as quadratic Lagrange nodes.
                    case "FACE", "EDGE", "CENTER", "BEZIER", "CONTROL", "PATCH16", "BEZIER16" -> {
                        continue;
                    }
                    case "BLOCK", "REGION", "TEMPLATE", "PATCH" -> {}
                    default -> throw new Problem("template.record", t[2]);
                }
            } else if (t[0].equals("1") || t[0].equals("3") || t[0].equals("4")) {
                int end = t[0].equals("1") ? 5 : t.length;
                for (int i = 2; i < end; i++) t[i] = rescale(t[i]);
            }
            result.append(String.join(" ", t)).append("\r\n");
        }
        if (!legacy || !scale) throw new Problem("template.header");
        return result.toString();
    }
}
