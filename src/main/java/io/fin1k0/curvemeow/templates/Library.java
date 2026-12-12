package io.fin1k0.curvemeow.templates;

import static java.nio.file.StandardCopyOption.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class Library {
    private final Path directory;

    public Library(Path config) {
        directory = config.resolve("meshtiles/templates");
    }

    private Path file(String name) {
        if (!name.matches("[\\p{L}0-9_ -]{1,48}"))
            throw new IllegalArgumentException("模板名限 1–48 个字母、数字、空格、下划线或短横线");
        return directory.resolve(name + ".mpd");
    }

    public List<String> list() throws IOException {
        Files.createDirectories(directory);
        try (var stream = Files.list(directory)) {
            return stream.map(p -> p.getFileName().toString())
                    .filter(s -> s.endsWith(".mpd"))
                    .sorted()
                    .map(s -> s.substring(0, s.length() - 4))
                    .toList();
        }
    }

    public void save(String name, Design d, boolean recipe, boolean replace) throws IOException {
        String text = Mpd.template(d, recipe);
        Files.createDirectories(directory);
        Path dest = file(name);
        if (!replace && Files.exists(dest)) throw new FileAlreadyExistsException(name);
        Path tmp = Files.createTempFile(directory, "write", ".tmp");
        try {
            Files.writeString(tmp, text);
            if (replace) Files.move(tmp, dest, REPLACE_EXISTING);
            else Files.move(tmp, dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public Mpd.Template load(String name) throws IOException {
        Path path = file(name);
        if (Files.size(path) > Mpd.TEMPLATE_LIMIT) throw new IOException("模板过大");
        return Mpd.read(Files.readString(path));
    }

    public static Mpd.Template paste(String text, boolean solid, int thickness) {
        if (text.stripLeading().startsWith("0 FILE")) return Mpd.read(text);
        String header =
                "0 FILE main.ldr\n"
                        + "0 !MESHTILES VERSION 3\n"
                        + "0 !MESHTILES SCALE 1048576\n"
                        + "0 !MESHTILES TEMPLATE SHAPE\n"
                        + "1 7 0 0 0 1 0 0 0 1 0 0 0 1 paste.ldr\n"
                        + "0 FILE paste.ldr\n"
                        + "0 !MESHTILES SHAPE ";
        try {
            return Mpd.read(
                    header + (solid ? "SOLID AUTO" : "SURFACE SHEET " + thickness) + "\n" + text);
        } catch (IllegalArgumentException e) {
            var m = java.util.regex.Pattern.compile("第 (\\d+) 行").matcher(e.getMessage());
            if (!m.find()) throw e;
            throw new IllegalArgumentException(
                    m.replaceFirst("第 " + Math.max(1, Integer.parseInt(m.group(1)) - 7) + " 行"), e);
        }
    }
}
