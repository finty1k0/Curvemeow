package io.finty.curvemeow;

import static io.finty.curvemeow.collision.Hull.*;

import io.finty.curvemeow.collision.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.*;

import java.nio.file.*;
import java.util.*;

public final class PrototypeChecks {
    static void ok(boolean value) {
        if (!value) throw new AssertionError();
    }

    static void near(double a, double b) {
        if (Math.abs(a - b) > 1e-7) throw new AssertionError(a + " != " + b);
    }

    public static void main(String[] args) throws Exception {
        MotionChecks.run();
        DraftUndoChecks.run();
        io.finty.curvemeow.client.EditorChecks.run();
        GridChecks.run();
        QuadChecks.run();
        RegionChecks.run();
        ManyRegions.run();
        BodyChecks.run();
        PartitionChecks.run();
        GroupChecks.run();
        DecalChecks.run();
        VoxelChecks.run();
        near(Mesh.CUBE.volume(), 1);
        near(Mesh.RAMP.volume(), .5);
        Hull ramp = new Hull(Mesh.RAMP);
        Box b = new Box(new V(.2, 1, .2), new V(.8, 2.8, .8));
        near(ramp.sweep(b, V.Y.mul(-1)).time(), .2);
        Motion m = new Motion(List.of(new Motion.Obstacle(V.ZERO, ramp)), List.of());
        Box foot = b.move(V.Y.mul(-.2));
        near(m.move(foot, new V(.1, -.08, 0), true).y(), .1);
        near(m.move(foot, new V(-.1, -.08, 0), true).y(), -.1);
        ok(!ramp.overlaps(foot) && ramp.overlaps(foot.move(V.Y.mul(-.01))));
        ok(
                Mesh.RAMP.triangles().stream()
                        .noneMatch(t -> Double.isFinite(t.ray(new V(.1, .9, -1), V.Z.mul(3)))));
        for (int x : new int[] {0, 1, 524288, 1048575, V.S})
            for (int y : new int[] {0, 1, 524288, 1048575, V.S})
                for (int z : new int[] {0, 1, 524288, 1048575, V.S}) {
                    V point = V.q(x, y, z);
                    ok(V.unpack(point.pack()).equals(point));
                }
        Face panel =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .5, .75),
                                        new V(.75, .5, .75),
                                        new V(.75, .5, 0)),
                                true)
                        .with(8, V.q(393216, 526336, 393216));
        ok(panel.eval(.5, .5).equals(panel.point(8)) && panel.divisions() == 2);
        Face wide =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .5, .5),
                                        new V(2, .5, .5),
                                        new V(2, .5, 0)),
                                true)
                        .with(5, new V(1, 526336.0 / V.S, .5))
                        .with(7, new V(1, 526336.0 / V.S, 0))
                        .with(8, new V(1, 526336.0 / V.S, .25));
        var pieces = Fragments.split(wide);
        ok(pieces.size() == 2 && Fragments.join(pieces).equals(wide));
        ok(pieces.get(V.ZERO).mesh().triangles().size() == 4);
        V x = V.X.mul(.25), y = V.Y.mul(.25), z = V.Z.mul(.25);
        Form cut = Form.patch(List.of(Face.of(List.of(x, y, z), false)));
        Form add =
                Form.patch(
                        List.of(
                                Face.of(List.of(V.ZERO, x, y), false),
                                Face.of(List.of(V.ZERO, y, z), false),
                                Face.of(List.of(V.ZERO, z, x), false)));
        var cube = io.finty.curvemeow.templates.Design.CUBE;
        var corner =
                cube.replay(
                        List.of(
                                new io.finty.curvemeow.templates.Design.Step(
                                        false, cut, V.ONE.mul(.03125))));
        near(corner.shape().mesh().volume(), 1 - 1. / 384);
        var restored =
                corner.replay(
                        List.of(
                                new io.finty.curvemeow.templates.Design.Step(
                                        true, add, V.ONE.mul(.03125))));
        near(restored.shape().mesh().volume(), 1);
        Form slope =
                Form.patch(List.of(Face.of(List.of(V.ZERO, V.Z, V.ONE, new V(1, 1, 0)), false)));
        near(Surgery.choices(cube.shape(), slope, false).get(0).result().mesh().volume(), .5);
        Face curved =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .5, 1),
                                        new V(1, .5, 1),
                                        new V(1, .5, 0)),
                                true)
                        .with(8, new V(.5, .625, .5));
        ok(Surgery.choices(cube.shape(), Form.patch(List.of(curved)), false).size() == 2);
        Path fixtures = Path.of("src/regression/fixtures/v3");
        var r = new Mpd.Region("minecraft:overworld", 0, 0);
        var entries = Mpd.readRegion(r, Files.readString(fixtures.resolve("ramp-region.mpd")));
        ok(entries.size() == 2);
        var first = entries.get(new V(15, 64, 0)).design();
        near(first.shape().mesh().volume(), .5);
        ok(first.shape().mesh().triangles().size() == 8 && first.history().size() == 1);
        near(Mpd.read(Mpd.template(first, true)).apply(cube).shape().mesh().volume(), .5);
        ok(Mpd.readRegion(r, Mpd.region(r, entries)).equals(entries));
        var qp = Mpd.read(Files.readString(fixtures.resolve("quad9.mpd"))).design();
        ok(qp.shape().mesh().triangles().size() == 8);
        var tp = Mpd.read(Files.readString(fixtures.resolve("tri6.mpd"))).design();
        ok(tp.shape().mesh().triangles().size() == 4);
        var split = Mpd.readRegion(r, Files.readString(fixtures.resolve("split-region.mpd")));
        ok(Mpd.readRegion(r, Mpd.region(r, split)).equals(split));
        ok(
                Fragments.join(
                                        Map.of(
                                                V.ZERO,
                                                split.get(new V(15, 64, 0)).design().shape(),
                                                V.X,
                                                split.get(new V(16, 64, 0)).design().shape()))
                                .nodes()
                                .size()
                        == 9);
        Set<V> poses = new HashSet<>();
        for (int i = 0; i < 24; i++)
            for (boolean mirrored : new boolean[] {true, false}) {
                Transform transform = new Transform(i, mirrored);
                poses.add(transform.apply(new V(.125, .25, .375)));
                near(
                        Mpd.read(Mpd.template(transform.apply(first), true))
                                .apply(cube)
                                .shape()
                                .mesh()
                                .volume(),
                        .5);
            }
        ok(poses.size() == 48);
        var draft = new io.finty.curvemeow.editor.Draft();
        draft.aim(V.ONE.mul(.5));
        draft.move(0, 1, List.of(V.X, V.Y, V.Z));
        draft.move(2, -1, List.of(V.Y, V.Z, V.X));
        ok(draft.cursor().equals(new V(.75, .5, .25)));
        draft.changeGrid(1);
        draft.select();
        draft.back();
        ok(draft.points().isEmpty());
        var frontFace = Face.of(List.of(V.ZERO, V.X, V.Y), false);
        var backFace = frontFace.map(v -> v.plus(V.Z));
        for (var face : List.of(frontFace, backFace)) {
            draft.reopen(face);
            draft.select();
        }
        draft.erase(new V(.1, .1, -1), V.Z.mul(4));
        ok(draft.faces().equals(List.of(backFace)));
        ok(draft.undoAddition());
        ok(draft.faces().isEmpty());
        draft.pen(3);
        for (V point : List.of(V.ZERO, V.X, V.Y)) {
            draft.aim(point);
            draft.select();
        }
        ok(draft.active() != null);
        draft.erase(V.ZERO, V.X);
        ok(draft.active() == null && draft.points().isEmpty());
        ok(
                Library.paste("3 16 0 0 0 0 0 -1048576 1048576 0 0", false, 0)
                                .design()
                                .shape()
                                .mesh()
                                .triangles()
                                .size()
                        == 1);
        Path runs = Files.createDirectories(Path.of("build", "regression"));
        Path world = Files.createTempDirectory(runs, "world-");
        var files = new io.finty.curvemeow.storage.RegionFiles(world);
        var right = new Mpd.Region("minecraft:overworld", 1, 0);
        var leftMap = Map.of(new V(511, -20, 0), split.get(new V(15, 64, 0)));
        var rightMap = Map.of(new V(512, -20, 0), split.get(new V(16, 64, 0)));
        files.save(Map.of(r, leftMap, right, rightMap));
        ok(files.load(r).equals(leftMap) && files.load(right).equals(rightMap));
        files.save(Map.of(r, Map.of()));
        ok(files.load(r).isEmpty());
        Files.writeString(world.resolve(r.name()), "broken");
        ok(files.load(r).equals(leftMap));
        try (var store = new io.finty.curvemeow.storage.RegionStore(world)) {
            store.change(r, new V(511, -20, 0), null);
        }
        ok(files.load(r).isEmpty());
        var rampDesign = Mpd.read(Mpd.template(first, true)).apply(cube);
        Face scoop =
                Face.of(
                                List.of(
                                        new V(.5, .5, 0),
                                        new V(.5, .5, 1),
                                        new V(1, .5, 1),
                                        new V(1, .5, 0)),
                                true)
                        .with(8, new V(.75, .375, .5));
        var shaped =
                rampDesign.replay(
                        List.of(
                                new Design.Step(
                                        false, Form.patch(List.of(scoop)), new V(.875, .75, .5))));
        near(
                Mpd.read(Mpd.template(shaped, true)).apply(cube).shape().mesh().volume(),
                shaped.shape().mesh().volume());
        ok(shaped.shape().mesh().volume() < .375);
        var decoded = Mpd.read(Mpd.template(shaped, true)).design();
        ok(!shaped.equals(decoded) && shaped.sameContent(decoded));
        ok(!shaped.sameContent(new Design(decoded.shape(), List.of())));
        var tri = Mesh.CUBE.triangles().get(0);
        var other = Mesh.CUBE.triangles().get(1);
        var pair = new Design(new Form(new Mesh(List.of(tri, other), false, 0)), List.of());
        for (var different : List.of(List.of(tri, tri), List.of(other, tri.flip())))
            ok(!pair.sameContent(new Design(new Form(new Mesh(different, false, 0)), List.of())));
        System.out.println("MPD BOUND ORDER PASS");
        var thin = new Hull(qp.shape().mesh());
        ok(
                thin.sweep(b, V.Y.mul(-12)) != null
                        && thin.sweep(b.move(V.Y.mul(-3)), V.Y.mul(12)) != null);
        var hollow = Mesh.box(new V(.25, .25, .25), new V(.75, .75, .75));
        var shell = Surgery.choices(cube.shape(), new Form(hollow), false).get(0).result().mesh();
        ok(!new Hull(shell).overlaps(new Box(V.ONE.mul(.4), V.ONE.mul(.6))));
        ok(new Hull(shell).overlaps(new Box(V.ONE.mul(.1), V.ONE.mul(.2))));
        for (long invalid : new long[] {Long.MIN_VALUE, 1048577, 1048577L << 21, 1048577L << 42}) {
            try {
                V.unpack(invalid);
                throw new AssertionError();
            } catch (IllegalArgumentException expected) {
            }
        }
        Face bridge =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .5, 1),
                                        new V(2, .5, 1),
                                        new V(2, .5, 0)),
                                true)
                        .with(8, new V(1, .5625, .5));
        var spanning = Fragments.split(bridge);
        ok(spanning.size() == 2);
        for (Form patch : spanning.values()) {
            var chosen = BatchCut.choose(cube, patch, false, true);
            ok(chosen.region().contains(new V(.5, .9, .5)));
            var step = new Design.Step(false, patch, chosen.seed());
            Design carved = new Design(chosen.result(), List.of(step));
            near(
                    Mpd.read(Mpd.template(carved, true)).apply(cube).shape().mesh().volume(),
                    chosen.result().mesh().volume());
        }
        var mapS =
                Fragments.split(
                        Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(0, .25, 1),
                                        new V(2, .5, 1),
                                        new V(2, .25, 0)),
                                true));
        ok(Fragments.join(mapS) != null);
        String migrated =
                Legacy.migrate(
                        "0 FILE main.ldr\n"
                                + "0 !MESHTILES VERSION 2\n"
                                + "0 !MESHTILES SCALE 4096\n"
                                + "0 !MESHTILES TEMPLATE SHAPE\n"
                                + "1 7 0 0 0 1 0 0 0 1 0 0 0 1 x.ldr\n"
                                + "0 FILE x.ldr\n"
                                + "0 !MESHTILES SHAPE SURFACE NONE\n"
                                + "3 16 0 0 0 0 0 -4096 4096 0 0");
        ok(Mpd.read(migrated).design().shape().mesh().triangles().get(0).b().equals(V.Z));
        List<Tri> overlapping = new ArrayList<>(Mesh.box(V.ZERO, V.ONE.mul(.75)).triangles());
        overlapping.addAll(Mesh.box(V.ONE.mul(.25), V.ONE).triangles());
        try {
            new Mesh(overlapping, true, 0);
            throw new AssertionError("accepted intersecting shells");
        } catch (IllegalArgumentException correct) {
        }
        var translated = Mesh.box(new V(.75, 0, 0), new V(1, .25, .25));
        List<Tri> two = new ArrayList<>(Mesh.box(V.ZERO, V.ONE.mul(.5)).triangles());
        two.addAll(translated.triangles());
        var multiple = new Form(new Mesh(two, true, 0));
        ok(
                Surgery.choices(multiple, cut, false).stream()
                        .allMatch(c -> c.result().mesh().contains(new V(.9, .1, .1))));
        // Simulate power loss after the first region rename but before the second.
        Path staging = Files.createTempDirectory(world, "stage");
        var fresh = new io.finty.curvemeow.storage.RegionFiles(staging);
        fresh.save(Map.of(r, leftMap, right, Map.of()));
        StringBuilder manifest = new StringBuilder();
        for (var region : List.of(r, right)) {
            var path = staging.resolve(region.name());
            var crc = new java.util.zip.CRC32C();
            crc.update(Files.readAllBytes(path));
            manifest.append(region.name())
                    .append(" ")
                    .append(Long.toHexString(crc.getValue()))
                    .append("\n");
            Files.copy(
                    path,
                    world.resolve(region.name() + (region == r ? "" : ".new")),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        Files.writeString(world.resolve(".curvemeow.commit"), manifest);
        files.recover();
        files.recover();
        ok(files.load(r).equals(leftMap) && files.load(right).isEmpty());
        // A failed write must be retried from the most recent immutable snapshot.
        Path failing = world.resolve("retry");
        try (var ioStore = new io.finty.curvemeow.storage.RegionStore(failing)) {
            ioStore.change(r, new V(511, -20, 0), leftMap.values().iterator().next());
            Files.writeString(failing, "file in place of directory");
            try {
                ioStore.flush();
                throw new AssertionError("unwritable region");
            } catch (java.util.concurrent.CompletionException correct) {
            }
            Files.delete(failing);
            ioStore.flush();
            ok(new io.finty.curvemeow.storage.RegionFiles(failing).load(r).equals(leftMap));
        }
        var shiftedCorner = new Transform(2, true);
        ok(shiftedCorner.apply(corner).history().size() == 1);
        var notch = new Transform(0, true).apply(corner);
        near(
                Mpd.read(Mpd.template(first, true)).apply(notch).shape().mesh().volume(),
                .5 - 1. / 384);
        near(Mpd.read(Mpd.template(first, false)).apply(notch).shape().mesh().volume(), .5);
        var invalidStep = new Design.Step(false, slope, new V(.3, .9, .5).snap());
        try {
            notch.replay(List.of(first.history().get(0), invalidStep));
            throw new AssertionError("partial replay");
        } catch (IllegalArgumentException correct) {
        }
        near(notch.shape().mesh().volume(), 1 - 1. / 384);
        try {
            Face.of(List.of(V.ZERO, V.X, V.Y, V.Z), false);
            throw new AssertionError("nonplanar QUAD4");
        } catch (IllegalArgumentException correct) {
        }
        try {
            Surgery.choices(cube.shape(), Form.patch(List.of(panel)), false);
            throw new AssertionError("floating edges");
        } catch (IllegalArgumentException correct) {
        }
        int[] rx = {-2, -1, -1, 0, 0, 1};
        int ri = 0;
        for (int pos : new int[] {-513, -512, -1, 0, 511, 512})
            ok(Mpd.Region.at("test", pos, 0).x() == rx[ri++]);
        var center = V.q(524288, 526336, 524288);
        Face t6 = Face.of(List.of(V.ZERO, V.X, V.ONE), true).with(5, center);
        Face q9 =
                new Face(
                        Face.of(List.of(V.ZERO, V.ONE, V.Y, V.Z), true).with(4, center).nodes(),
                        16);
        for (int j = 0; j <= 16; j++) ok(t6.eval(0, j / 16.).equals(q9.eval(j / 16., 0)));
        V odd = V.q(3, 0, 0);
        ok(Face.of(List.of(V.ZERO, odd, V.Z), true).eval(.5, 0).x() == 1.5 / V.S);
        System.out.println("Curvemeow checks passed");
    }
}
