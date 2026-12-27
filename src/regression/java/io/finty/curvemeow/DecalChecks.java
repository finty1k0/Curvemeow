package io.finty.curvemeow;

import static io.finty.curvemeow.BodyChecks.reject;
import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.decoration.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.storage.*;
import io.finty.curvemeow.sync.DecalPatch;
import io.finty.curvemeow.templates.*;

import java.nio.file.*;
import java.util.*;

final class DecalChecks {
    static final Form cube = Design.CUBE.shape();
    static final Tri top =
            Mesh.CUBE.triangles().stream()
                    .filter(t -> t.normal().equals(V.Y))
                    .findFirst()
                    .orElseThrow();

    static V p(double x, double z) {
        return new V(x, 1, z);
    }

    static List<V> stripe(double x, double end) {
        return List.of(p(x, 0), p(end, 0), p(end, 1), p(x, 1));
    }

    static Decal layer(String material, List<V> ps) {
        return Decal.of(top, false, 1, material, ps);
    }

    static double area(List<SurfacePartition.Piece> pieces, Decal d) {
        return pieces.stream()
                .filter(p -> p.paint() == d)
                .mapToDouble(p -> p.triangle().cross().len() * .5)
                .sum();
    }

    static void run() throws Exception {
        var base = layer("minecraft:oak_planks", List.of());
        var line = layer("#FFFFFF", stripe(.25, .75));
        var flag = layer("#fa0011", List.of(p(0, 0), p(.5, 0), p(.5, .5), p(0, .5)));
        var parts = SurfacePartition.bake(cube, List.of(base, line, flag));
        near(area(parts, null), 5);
        near(area(parts, base), .375);
        near(area(parts, line), .375);
        near(area(parts, flag), .25);
        ok(SurfacePartition.bake(cube, List.of(line, base)).size() == 12);
        var elbow =
                layer(
                        "#ff6600",
                        List.of(p(0, 0), p(1, 0), p(1, .25), p(.25, .25), p(.25, 1), p(0, 1)));
        parts = SurfacePartition.bake(cube, List.of(elbow));
        near(area(parts, elbow), .4375);
        near(area(parts, null), 6 - .4375);
        reject(() -> layer("#00ff00", List.of(p(0, 0), p(1, 1), p(0, 1), p(1, 0))));
        reject(() -> layer("bad", List.of()));
        reject(() -> Design.CUBE.withDecals(Collections.nCopies(Decal.LIMIT + 1, base)));
        var stroke =
                new Stroke(V.ZERO, top, false, top.center().snap(), "#FFFFFF", stripe(.25, 1.75));
        ok(DecalPatch.decode(DecalPatch.encode(stroke)).equals(stroke));
        reject(() -> DecalPatch.decode("bad"));
        var cross = stroke.place(Map.of(V.ZERO, cube, V.X, cube, V.X.mul(3), cube));
        ok(cross.size() == 2 && cross.get(0).decal().style().equals(cross.get(1).decal().style()));
        for (var item : cross)
            near(item.preview().stream().mapToDouble(t -> t.cross().len() * .5).sum(), .75);
        var remove = new Stroke(V.ZERO, top, false, p(.3, .1), "", List.of());
        ok(remove.pick(cube, List.of(base, line, flag)) == flag);
        var cut =
                Design.CUBE
                        .withDecals(List.of(base, line))
                        .reshape(new Form(Mesh.box(V.ZERO, new V(.5, 1, 1))), List.of());
        ok(cut.decals().size() == 2);
        near(area(SurfacePartition.bake(cut.shape(), cut.decals()), cut.decals().get(1)), .25);
        var gone = cut.reshape(new Form(Mesh.box(V.ZERO, new V(.5, .5, 1))), List.of());
        ok(gone.decals().isEmpty());
        checkCurves();
        checkFiles();
        samples();
        System.out.println(
                "DECAL PARTITION, LAYERS, CURVES, CROSS-CELL, TEMPLATE AND STORAGE PASS");
    }

    private static void samples() {
        var random = new Random(345);
        var ps = new ArrayList<Decal>();
        for (int i = 0; i < 7; i++) {
            var poly = new ArrayList<V>();
            for (int j = 0; j < 8; j++) {
                double a = Math.PI * j / 4, radius = .12 + .35 * random.nextDouble();
                poly.add(p(.5 + radius * Math.cos(a), .5 + radius * Math.sin(a)));
            }
            ps.add(layer("#012345", poly));
        }
        var pieces = SurfacePartition.bake(cube, ps);
        near(pieces.stream().mapToDouble(t -> t.triangle().cross().len() * .5).sum(), 6);
        for (int j = 0; j < 400; j++) {
            V q = p(random.nextDouble(), random.nextDouble());
            Decal expected = null;
            for (var d : ps) if (d.covers(q)) expected = d;
            int count = 0;
            for (var piece : pieces)
                if (Double.isFinite(piece.triangle().ray(q.plus(V.Y.mul(.1)), V.Y.mul(-.2)))) {
                    ok(piece.paint() == expected);
                    count++;
                }
            ok(count == 1);
        }
    }

    private static void checkCurves() {
        Face f =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .5, 1),
                                        new V(1, .5, 1),
                                        new V(1, .5, 0)),
                                true)
                        .with(8, new V(.5, .625, .5));
        var form = Form.patch(List.of(f));
        var d = Decal.of(form.mesh().triangles().get(0), true, 1, "#123456", stripe(.25, .75));
        var pieces = SurfacePartition.bake(form, List.of(d));
        double projected = 0;
        for (var piece : pieces) {
            for (V point : piece.triangle().points())
                near(point.minus(piece.source().a()).dot(piece.source().normal()), 0);
            if (piece.paint() != null) {
                ok(piece.back());
                projected += piece.triangle().cross().y() * .5;
            }
        }
        near(projected, .5);
        var design = new Design(form, List.of(), List.of(d));
        ok(Mpd.read(Mpd.template(design, false)).design().sameContent(design));
        for (int i = 0; i < 24; i++) {
            var rotated = new Transform(i, true).apply(design);
            near(
                    area(
                            SurfacePartition.bake(rotated.shape(), rotated.decals()),
                            rotated.decals().get(0)),
                    area(pieces, d));
        }
    }

    private static void checkFiles() throws Exception {
        var path =
                Files.createTempDirectory(
                        Files.createDirectories(Path.of("build/regression")), "decals-");
        var region = Mpd.Region.at("minecraft:overworld", -2, 8);
        V a = new V(-2, -60, 8), b = a.plus(V.X);
        var first = layer("#FAFAFA", stripe(.125, .25));
        var second = layer("#fafafa", stripe(.625, .75));
        ok(first.style().equals(second.style()));
        var d = Design.CUBE.withDecals(List.of(first, second));
        var entry = new Mpd.Entry("minecraft:stone", 11, d);
        var plain = new Mpd.Entry("minecraft:stone", 12, Design.CUBE);
        String old = Mpd.region(region, Map.of(a, plain));
        ok(Mpd.readRegion(region, old.replace("VERSION 4", "VERSION 3")).get(a).equals(plain));
        ok(Mpd.read(Mpd.template(Design.CUBE, false)).design().equals(Design.CUBE));
        var records = Map.of(a, entry, b, entry, V.Z.plus(b), plain);
        String text = Mpd.region(region, records);
        ok(
                text.contains("VERSION 5")
                        && text.lines().filter(l -> l.contains(" DECAL ")).count() == 1);
        var loaded = Mpd.readRegion(region, text);
        ok(loaded.equals(records));
        ok(
                loaded.get(a).design().decals().get(0).style()
                        == loaded.get(b).design().decals().get(1).style());
        reject(() -> Mpd.readRegion(region, text.replace("VERSION 5", "VERSION 4")));
        reject(() -> Mpd.readRegion(region, text.replace("DECAL 1", "DECAL 2")));
        reject(() -> Mpd.readRegion(region, text.replace(" F 1 ", " F 3 ")));
        var recipe = Mpd.template(d, true);
        ok(recipe.contains("VERSION 4") && Mpd.read(recipe).apply(Design.CUBE).equals(d));
        ok(Mpd.read(Mpd.template(d, false)).apply(Design.CUBE).equals(d));
        var disk = new RegionFiles(path);
        disk.save(Map.of(region, Map.of(a, plain)));
        disk.save(Map.of(region, records));
        ok(disk.load(region).equals(records));
        var future =
                com.github.luben.zstd.Zstd.compress(
                        text.replace("VERSION 5", "VERSION 99")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(path.resolve(region.name()), future);
        try {
            disk.load(region);
            throw new AssertionError("downgraded region");
        } catch (java.io.IOException expected) {
            ok(Arrays.equals(future, Files.readAllBytes(path.resolve(region.name()))));
        }
    }
}
