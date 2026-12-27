package io.finty.curvemeow.templates;

import static io.finty.curvemeow.geometry.V.S;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** LDraw MPD with v3/v4 templates and v3–v5 regions. */
public final class Mpd {
    public record Region(String dimension, int x, int z) {
        public static Region at(String dimension, int x, int z) {
            return new Region(dimension, Math.floorDiv(x, 512), Math.floorDiv(z, 512));
        }

        public V origin() {
            return new V(x * 512L, 0, z * 512L);
        }

        public String name() {
            return "r." + x + "." + z + ".mpd.zst";
        }
    }

    public record Group(UUID id, int size) {
        public Group {
            Objects.requireNonNull(id);
            if (size < 1 || size > 16777216)
                throw new IllegalArgumentException("Invalid member count");
        }
    }

    public record Entry(
            String block, long revision, Design design, Group group, Surface.Binding surface) {
        public Entry(String block, long revision, Design design, Group group) {
            this(block, revision, design, group, null);
        }

        public Entry(String block, long revision, Design design) {
            this(block, revision, design, null);
        }
    }

    public record Template(Design design, boolean recipe) {
        public Design apply(Design current) {
            if (!recipe) return new Design(design.shape(), List.of(), design.decals());
            Design result = current.replay(design.history());
            if (design.decals().isEmpty()) return result;
            var layers = new ArrayList<>(result.decals());
            layers.addAll(design.decals());
            return result.withDecals(layers);
        }
    }

    static final String META = "0 !MESHTILES ";
    public static final int TEMPLATE_LIMIT = 2 << 20, REGION_LIMIT = 64 << 20;
    private final StringBuilder header;
    private final DecalCodec.Writer paint = new DecalCodec.Writer();

    private Mpd(int version) {
        header =
                new StringBuilder(
                        "0 FILE main.ldr\n0 Curvemeow\n"
                                + META
                                + "VERSION "
                                + version
                                + "\n"
                                + META
                                + "SCALE "
                                + S
                                + "\n");
    }

    private final StringBuilder refs = new StringBuilder(), body = new StringBuilder();
    private final Map<Form, String> shapes = new LinkedHashMap<>();
    private final Map<Form, String> patches = new LinkedHashMap<>();
    private final Map<Face, String> sources = new LinkedHashMap<>();
    private final Map<List<Design.Step>, String> histories = new LinkedHashMap<>();

    public static String template(Design d, boolean recipe) {
        if (recipe && d.history().isEmpty() && d.decals().isEmpty())
            throw new Problem("history.empty");
        Mpd m = new Mpd(d.decals().isEmpty() ? 3 : 4);
        m.header
                .append(META)
                .append(recipe ? "TEMPLATE RECIPE " + m.history(d) : "TEMPLATE SHAPE")
                .append('\n');
        m.place(V.ZERO, d.shape());
        m.paint.write(m.refs, V.ZERO, d.decals());
        return m.finish(TEMPLATE_LIMIT);
    }

    public static String region(Region region, Map<V, Entry> records) {
        Mpd m =
                new Mpd(
                        records.values().stream().anyMatch(e -> !e.design.decals().isEmpty())
                                ? 5
                                : 4);
        m.header.append(
                META + "REGION " + region.dimension + " " + region.x + " " + region.z + "\n");
        new TreeMap<>(records)
                .forEach(
                        (p, e) -> {
                            if (e.group != null && e.design.equals(Design.CUBE)) {
                                m.header.append(
                                        META
                                                + "MEMBER "
                                                + e.block
                                                + " "
                                                + e.revision
                                                + " "
                                                + e.group.id
                                                + " "
                                                + e.group.size
                                                + " "
                                                + ints(p.minus(region.origin()))
                                                + "\n");
                                return;
                            }
                            m.header.append(
                                    META
                                            + "BLOCK "
                                            + e.block
                                            + " "
                                            + m.history(e.design)
                                            + " "
                                            + e.revision
                                            + (e.group == null
                                                    ? ""
                                                    : " " + e.group.id + " " + e.group.size)
                                            + "\n");
                            m.place(p.minus(region.origin()), e.design.shape());
                            m.paint.write(m.refs, p.minus(region.origin()), e.design.decals());
                        });
        return SurfaceCodec.append(m.finish(REGION_LIMIT), records);
    }

    public static Map<V, Entry> readRegion(Region r, String text) {
        var entries = new MpdReader(text, r).entries;
        SurfaceCodec.read(text, entries);
        return entries;
    }

    public static Template read(String text) {
        return new MpdReader(text, null).template;
    }

    private String history(Design d) {
        if (d.history().isEmpty()) return "-";
        return histories.computeIfAbsent(
                d.history(),
                steps -> {
                    String id = "h" + (histories.size() + 1);
                    int i = 0;
                    for (var s : steps) {
                        String name =
                                patches.computeIfAbsent(
                                        s.patch(), p -> "p" + (patches.size() + 1) + ".ldr");
                        refs.append(
                                META
                                        + "STEP "
                                        + id
                                        + " "
                                        + (++i)
                                        + (s.add() ? " ADD " : " CUT ")
                                        + name
                                        + " "
                                        + q(s.seed())
                                        + "\n");
                    }
                    return id;
                });
    }

    private void place(V p, Form f) {
        String name = shapes.computeIfAbsent(f, k -> "m" + (shapes.size() + 1) + ".ldr");
        header.append("1 7 " + ld(p) + " 1 0 0 0 1 0 0 0 1 " + name + "\n");
    }

    private String finish(int limit) {
        shapes.forEach((f, id) -> write(f, id, false));
        patches.forEach((f, id) -> write(f, id, true));
        sources.forEach(
                (face, name) -> {
                    body.append(
                            "\n0 FILE "
                                    + name
                                    + "\n"
                                    + META
                                    + "SOURCE "
                                    + face.type()
                                    + " "
                                    + face.minDiv()
                                    + "\n");
                    for (int i = 0; i < face.nodes().size(); i++) {
                        V p = face.nodes().get(i);
                        if (p != null && !p.floor().equals(V.ZERO))
                            refs.append(
                                    META + "CELL " + name + " " + i + " " + ints(p.floor()) + "\n");
                        body.append(
                                META
                                        + "SAMPLE "
                                        + i
                                        + " "
                                        + (p == null ? "AUTO" : q(p.minus(p.floor())))
                                        + "\n");
                    }
                });
        String out = header.append(refs).append(body).toString().replace("\n", "\r\n");
        if (out.getBytes(StandardCharsets.UTF_8).length > limit)
            throw new Problem("template.mpd_size");
        return out;
    }

    private static String ints(V p) {
        return Math.round(p.x()) + " " + Math.round(p.y()) + " " + Math.round(p.z());
    }

    private static String q(V p) {
        return ints(p.mul(S));
    }

    private static String ld(V p) {
        return q(new V(p.x(), -p.y(), -p.z()));
    }

    private void triangle(Tri t) {
        body.append("3 16 " + ld(t.a()) + " " + ld(t.b()) + " " + ld(t.c()) + "\n");
    }

    private void write(Form f, String name, boolean patch) {
        Mesh mesh = f.mesh();
        body.append(
                "\n0 FILE "
                        + name
                        + "\n"
                        + META
                        + (patch
                                ? "PATCH"
                                : mesh.solid()
                                        ? "SHAPE SOLID AUTO"
                                        : "SHAPE SURFACE SHEET " + mesh.thickness())
                        + "\n");
        Set<Tri> bound = new HashSet<>();
        Map<Mesh.Edge, String> ids = new HashMap<>();
        int i = 0;
        for (var part : f.parts()) {
            String id = "f" + (++i);
            Face face = part.face();
            if (part.delta() != null) {
                String src =
                        sources.computeIfAbsent(face, k -> "s" + (sources.size() + 1) + ".ldr");
                refs.append(
                        META
                                + "BIND "
                                + name
                                + " "
                                + id
                                + " "
                                + src
                                + " "
                                + ints(part.delta())
                                + "\n");
                body.append(META + "FRAGMENT " + id + " " + part.triangles().size() + "\n");
            } else {
                StringBuilder loop = new StringBuilder();
                int k = face.corners();
                for (int j = 0; j < k; j++) {
                    Mesh.Edge edge = new Mesh.Edge(face.point(j), face.point((j + 1) % k));
                    V mid = face.minDiv() == 1 ? null : face.nodes().get(k + j);
                    String key = ids.get(edge.key());
                    if (key == null) {
                        key = "e" + (ids.size() + 1);
                        ids.put(edge.key(), key);
                        body.append(
                                META
                                        + "EDGE "
                                        + key
                                        + (mid == null ? " LINE " : " MID ")
                                        + q(edge.key().a())
                                        + " "
                                        + (mid == null ? "" : q(mid) + " ")
                                        + q(edge.key().b())
                                        + "\n");
                    }
                    loop.append(edge.equals(edge.key()) ? " +" : " -").append(key);
                }
                body.append(
                        META
                                + "FACE "
                                + id
                                + " "
                                + face.type()
                                + " "
                                + face.minDiv()
                                + " "
                                + part.triangles().size()
                                + loop
                                + "\n");
                if (face.nodes().size() == 9)
                    body.append(
                            META
                                    + "CENTER "
                                    + (face.nodes().get(8) == null ? "AUTO" : q(face.point(8)))
                                    + "\n");
            }
            part.triangles().forEach(this::triangle);
            bound.addAll(part.triangles());
        }
        for (Tri t : mesh.triangles()) if (!bound.contains(t)) triangle(t);
    }
}
