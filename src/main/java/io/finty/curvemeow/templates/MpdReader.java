package io.finty.curvemeow.templates;

import static io.finty.curvemeow.geometry.V.S;
import static io.finty.curvemeow.templates.Mpd.*;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.geometry.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

final class MpdReader {
    private record Row(int line, String[] t) {}

    private record Link(String source, V delta) {}

    private record Edge(V a, V mid, V b) {}

    private record Placement(
            V p, String block, String history, long rev, String name, Group group) {}

    private final Map<String, List<Row>> files = new LinkedHashMap<>();
    private final Map<String, Map<Integer, V>> cells = new HashMap<>();
    private final Map<String, Link> links = new HashMap<>();
    private final Map<String, Face> sources = new HashMap<>();
    private final Map<String, Form> models = new HashMap<>();
    final Map<V, Entry> entries = new LinkedHashMap<>();
    Template template;
    private int line;

    MpdReader(String input, Region expected) {
        this(input, expected, 0);
    }

    MpdReader(String input, Region expected, int headerLines) {
        try {
            check(
                    input.getBytes(StandardCharsets.UTF_8).length
                            <= (expected == null ? TEMPLATE_LIMIT : REGION_LIMIT),
                    "mpd.size");
            List<Row> rows = null;
            for (String raw : input.lines().toList()) {
                line++;
                String s = raw.strip();
                if (s.isEmpty()) continue;
                if (s.startsWith("0 FILE ")) {
                    String name = name(s.substring(7));
                    rows = new ArrayList<>();
                    check(files.put(name, rows) == null, "mpd.duplicate_file");
                    continue;
                }
                if (s.startsWith(META)) s = s.substring(META.length());
                else if (s.startsWith("0 !")) throw fail("mpd.meta");
                else if (s.startsWith("0 ")) continue;
                if (rows == null) throw fail("mpd.file");
                rows.add(new Row(line, s.split("\\s+")));
            }
            check(!files.isEmpty(), "mpd.main");
            parse(files.values().iterator().next(), expected);
        } catch (RuntimeException e) {
            throw new Problem("error.line", Math.max(1, line - headerLines), e);
        }
    }

    private static IllegalArgumentException fail(String msg, Object... args) {
        return new Problem(msg, args);
    }

    private static void check(boolean ok, String msg, Object... args) {
        if (!ok) throw fail(msg, args);
    }

    private static String name(String s) {
        check(s.matches("[a-zA-Z0-9_-]+[.](ldr|dat|mpd)"), "mpd.name", s);
        return s.toLowerCase(Locale.ROOT);
    }

    private String[] row(Row r) {
        line = r.line;
        return r.t;
    }

    private static int n(String v) {
        return Integer.parseInt(v);
    }

    private static V point(String[] t, int i) {
        return V.q(n(t[i]), n(t[i + 1]), n(t[i + 2]));
    }

    private static V offset(String[] t, int i) {
        V p = new V(n(t[i]), n(t[i + 1]), n(t[i + 2]));
        check(p.len() <= 86000200, "mpd.offset");
        return p;
    }

    private static long translation(String value) {
        long v = Long.parseLong(value);
        check(v % S == 0 && Math.abs(v / S) < Integer.MAX_VALUE, "mpd.placement");
        return v / S;
    }

    private void parse(List<Row> main, Region region) {
        var paint = new DecalCodec.Reader();
        boolean decorated = false;
        boolean version = false, grouped = false, scale = false, kind = false;
        String recipe = null;
        String[] block = null;
        List<Placement> places = new ArrayList<>();
        List<Row> steps = new ArrayList<>();
        for (Row r : main) {
            String[] t = row(r);
            if (block != null) check(t[0].equals("1"), "mpd.block");
            switch (t[0]) {
                case "VERSION" -> {
                    decorated = t[1].equals(region == null ? "4" : "5");
                    grouped = region != null && (t[1].equals("4") || decorated);
                    check(!version && (decorated || grouped || t[1].equals("3")), "mpd.version");
                    version = true;
                }
                case "SCALE" -> {
                    check(!scale && n(t[1]) == S, "mpd.scale");
                    scale = true;
                }
                case "REGION" -> {
                    check(!kind && new Region(t[1], n(t[2]), n(t[3])).equals(region), "mpd.region");
                    kind = true;
                }
                case "TEMPLATE" -> {
                    check(!kind && region == null, "mpd.kind");
                    kind = true;
                    if (t[1].equals("RECIPE")) recipe = t[2];
                    else check(t[1].equals("SHAPE"), "mpd.kind");
                }
                case "MEMBER" -> {
                    check(grouped && t.length == 8, "mpd.block");
                    V p = new V(n(t[5]), n(t[6]), n(t[7]));
                    long rev = Long.parseLong(t[2]);
                    check(
                            rev >= 0 && p.x() >= 0 && p.x() < 512 && p.z() >= 0 && p.z() < 512,
                            "mpd.position");
                    var entry =
                            new Entry(
                                    t[1],
                                    rev,
                                    Design.CUBE,
                                    new Group(UUID.fromString(t[3]), n(t[4])));
                    check(entries.put(p.plus(region.origin()), entry) == null, "mpd.duplicate_pos");
                }
                case "BLOCK" -> {
                    check(region != null && (t.length == 4 || grouped && t.length == 6), "BLOCK");
                    block = t;
                }
                case "1" -> {
                    check(
                            t.length == 15
                                    && String.join(" ", Arrays.copyOfRange(t, 5, 14))
                                            .equals("1 0 0 0 1 0 0 0 1"),
                            "mpd.matrix");
                    V p = new V(translation(t[2]), -translation(t[3]), -translation(t[4]));
                    if (region == null) {
                        check(p.equals(V.ZERO), "mpd.origin");
                        places.add(
                                new Placement(
                                        p,
                                        "",
                                        recipe == null ? "-" : recipe,
                                        0,
                                        name(t[14]),
                                        null));
                    } else {
                        check(
                                block != null
                                        && p.x() >= 0
                                        && p.x() < 512
                                        && p.z() >= 0
                                        && p.z() < 512,
                                "mpd.position");
                        long rev = Long.parseLong(block[3]);
                        check(rev >= 0, "mpd.revision");
                        places.add(
                                new Placement(
                                        p.plus(region.origin()),
                                        block[1],
                                        block[2],
                                        rev,
                                        name(t[14]),
                                        block.length == 6
                                                ? new Group(UUID.fromString(block[4]), n(block[5]))
                                                : null));
                    }
                    block = null;
                }
                case "DECAL", "PAINT" -> {
                    check(decorated, "decal.data");
                    paint.read(t);
                }
                case "STEP" -> steps.add(r);
                case "CELL" ->
                        check(
                                cells.computeIfAbsent(name(t[1]), k -> new HashMap<>())
                                                .put(n(t[2]), offset(t, 3))
                                        == null,
                                "mpd.cell");
                case "BIND" ->
                        check(
                                links.put(
                                                name(t[1]) + "/" + t[2],
                                                new Link(name(t[3]), offset(t, 4)))
                                        == null,
                                "mpd.bind");
                default -> throw fail("mpd.command", t[0]);
            }
        }
        check(version && scale && kind && block == null, "mpd.header");
        Map<String, List<Design.Step>> histories = new HashMap<>();
        histories.put("-", List.of());
        for (Row r : steps) {
            String[] t = row(r);
            var history = histories.computeIfAbsent(t[1], k -> new ArrayList<>());
            check(n(t[2]) == history.size() + 1 && history.size() < 128, "mpd.step");
            check(t[3].equals("ADD") || t[3].equals("CUT"), "mpd.operation");
            V seed = point(t, 5);
            history.add(new Design.Step(t[3].equals("ADD"), model(name(t[4]), true), seed));
        }
        for (var p : places) {
            var history = histories.get(p.history);
            check(history != null, "mpd.history");
            Design d =
                    new Design(
                            model(p.name, false),
                            history,
                            paint.take(region == null ? V.ZERO : p.p.minus(region.origin())));
            check(
                    entries.put(p.p, new Entry(p.block, p.rev, d, p.group)) == null,
                    "mpd.duplicate_pos");
            if (region == null) template = new Template(d, recipe != null);
        }
        paint.finish();
        if (region == null)
            check(
                    entries.size() == 1
                            && (recipe == null
                                    || !template.design().history().isEmpty()
                                    || !template.design().decals().isEmpty()),
                    "mpd.reference");
        check(
                links.isEmpty() && models.size() + sources.size() + 1 == files.size(),
                "mpd.unresolved");
    }

    private Face source(String name) {
        if (sources.containsKey(name)) return sources.get(name);
        var data = files.get(name);
        String[] h = row(data.get(0));
        check(h[0].equals("SOURCE"), "mpd.source");
        int count =
                switch (h[1]) {
                    case "QUAD9" -> 9;
                    case "TRI6" -> 6;
                    default -> throw fail("mpd.surface");
                };
        V[] points = new V[count];
        Set<Integer> seen = new HashSet<>();
        for (int j = 1; j < data.size(); j++) {
            String[] s = row(data.get(j));
            int i = n(s[1]);
            check(s[0].equals("SAMPLE") && seen.add(i) && i >= 0 && i < count, "mpd.node");
            if (!s[2].equals("AUTO"))
                points[i] =
                        point(s, 2)
                                .plus(cells.getOrDefault(name, Map.of()).getOrDefault(i, V.ZERO));
        }
        check(seen.size() == count, "mpd.nodes");
        Face f = new Face(Arrays.asList(points), n(h[2]));
        sources.put(name, f);
        return f;
    }

    private static List<Tri> polygons(String[] t) {
        int k = n(t[0]);
        check((k == 3 || k == 4) && t.length == 2 + k * 3, "mpd.format");
        List<V> pts = new ArrayList<>();
        for (int i = 2; i < t.length; i += 3)
            pts.add(V.q(n(t[i]), -(long) n(t[i + 1]), -(long) n(t[i + 2])));
        return Face.of(pts, false).tessellate(1);
    }

    private Form model(String name, boolean patch) {
        List<Row> data = files.get(name);
        check(data != null && !data.isEmpty(), "mpd.missing", name);
        String[] h = row(data.get(0));
        check(h[0].equals(patch ? "PATCH" : "SHAPE"), "mpd.type", name);
        if (models.containsKey(name)) return models.get(name);
        boolean solid = !patch && h[1].equals("SOLID");
        if (!patch)
            check(
                    solid ? h[2].equals("AUTO") : h[1].equals("SURFACE") && h[2].equals("SHEET"),
                    "mpd.collision");
        int thickness = patch || solid ? 0 : n(h[3]);
        Map<String, Edge> edges = new HashMap<>();
        Set<String> ids = new HashSet<>();
        List<Tri> all = new ArrayList<>();
        List<Form.Part> parts = new ArrayList<>();
        for (int i = 1; i < data.size(); i++) {
            String[] t = row(data.get(i));
            switch (t[0]) {
                case "3", "4" -> all.addAll(polygons(t));
                case "EDGE" -> {
                    boolean mid = t[2].equals("MID");
                    check(mid || t[2].equals("LINE"), "mpd.edge");
                    check(
                            edges.put(
                                            t[1],
                                            new Edge(
                                                    point(t, 3),
                                                    mid ? point(t, 6) : null,
                                                    point(t, mid ? 9 : 6)))
                                    == null,
                            "mpd.duplicate_edge");
                }
                case "FACE", "FRAGMENT" -> {
                    check(ids.add(t[1]), "mpd.duplicate_face");
                    Face face;
                    V delta = null;
                    int count;
                    if (t[0].equals("FRAGMENT")) {
                        Link link = links.remove(name + "/" + t[1]);
                        check(link != null, "mpd.missing_bind");
                        face = source(link.source);
                        delta = link.delta;
                        count = n(t[2]);
                    } else {
                        count = n(t[4]);
                        List<V> corners = new ArrayList<>(), mids = new ArrayList<>();
                        V end = null;
                        for (int j = 5; j < t.length; j++) {
                            Edge e = edges.get(t[j].substring(1));
                            check(e != null, "mpd.unknown_edge");
                            if (t[j].startsWith("-")) e = new Edge(e.b, e.mid, e.a);
                            else check(t[j].startsWith("+"), "mpd.direction");
                            check(end == null || end.equals(e.a), "mpd.disconnected");
                            corners.add(e.a);
                            mids.add(e.mid);
                            end = e.b;
                        }
                        check(corners.get(0).equals(end), "mpd.open");
                        if (t[2].equals("TRI6") || t[2].equals("QUAD9")) corners.addAll(mids);
                        if (t[2].equals("QUAD9")) {
                            String[] center = row(data.get(++i));
                            check(center[0].equals("CENTER"), "mpd.center");
                            corners.add(center[1].equals("AUTO") ? null : point(center, 1));
                        }
                        face = new Face(corners, n(t[3]));
                        check(face.type().equals(t[2]), "mpd.face");
                    }
                    check(count > 0 && count <= 8192, "mpd.count");
                    List<Tri> tris = new ArrayList<>();
                    for (int j = 0; j < count; j++) {
                        String[] tri = row(data.get(++i));
                        check(tri[0].equals("3"), "mpd.triangles");
                        tris.addAll(polygons(tri));
                    }
                    if (delta == null) {
                        int d = (int) Math.sqrt(count / (face.corners() == 3 ? 1 : 2));
                        check(
                                d >= face.divisions() && d <= 64 && (d & (d - 1)) == 0,
                                "mpd.subdivision");
                        List<Tri> calculated = face.tessellate(d);
                        check(
                                calculated.size() == count
                                        && vertices(tris).equals(vertices(calculated)),
                                "mpd.mismatch",
                                t[1]);
                    }
                    parts.add(new Form.Part(face, delta, tris));
                    all.addAll(tris);
                }
                default -> throw fail("mpd.unsupported", t[0]);
            }
            check(all.size() <= 8192, "mpd.limit");
        }
        Form f = new Form(new Mesh(all, solid, thickness), parts);
        models.put(name, f);
        return f;
    }

    private static Set<V> vertices(List<Tri> ts) {
        Set<V> points = new HashSet<>();
        for (Tri t : ts) points.addAll(t.points());
        return points;
    }
}
