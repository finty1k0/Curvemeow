package verify;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.storage.*;
import io.finty.curvemeow.templates.*;
import io.finty.curvemeow.templates.Mpd.*;

import java.nio.file.*;
import java.util.*;

public class SurfaceChecks {
    public static void main(String[] args) throws Exception {
        var idx =
                new io.finty.curvemeow.forge.SectionIndex(
                        new net.minecraft.core.BlockPos(-3, -63, -1),
                        new net.minecraft.core.BlockPos(37, 7, 15));
        long cells = 0;
        for (var section : idx) {
            assert idx.part(
                            idx.ordinal(
                                    section.min().getX(),
                                    section.min().getY(),
                                    section.min().getZ()))
                    .equals(section);
            cells += section.size();
        }
        assert cells == 41L * 71 * 17 && idx.count() == 4 * 5 * 2;
        assert new io.finty.curvemeow.forge.SectionIndex(
                                net.minecraft.core.BlockPos.ZERO,
                                new net.minecraft.core.BlockPos(1023, 127, 1023))
                        .volume()
                == 134217728L;
        var rng = new java.util.Random(1);
        for (int n : new int[] {1, 2, 3, 5, 37, 97, 4096, 9999}) {
            var data = new int[4096];
            for (int i = 0; i < data.length; i++)
                data[i] = n == 9999 ? (i == 8 ? 7 : -1) : rng.nextInt(n) - 1;
            var codes = SectionPalette.pack(data, data.length);
            var bytes = new java.io.ByteArrayOutputStream();
            codes.write(new java.io.DataOutputStream(bytes));
            var copy =
                    SectionPalette.read(
                            new java.io.DataInputStream(
                                    new java.io.ByteArrayInputStream(bytes.toByteArray())));
            for (int i = 0; i < data.length; i++) assert copy.get(i) == data[i];
        }
        V origin = new V(-512, -40, 512);
        Face f =
                Face.of(List.of(V.ZERO, V.X, V.X.plus(V.Z), V.Z), true).with(8, new V(.5, .75, .5));
        var src = Surface.create(origin, f, Surface.Kind.CUT);
        var ramp = new Design(new Form(Mesh.RAMP), List.of());
        var a = Region.at("test", -513, 512);
        var b = Region.at("test", -512, 512);
        var dir = Files.createTempDirectory(Path.of("build/regression"), "save");
        var left = origin.minus(V.X);
        var main = new HashMap<V, Entry>();
        var files = new RegionFiles(dir);
        for (int i = 0; i < 128; i++) {
            V p = origin.plus(new V(i % 16, i / 16, 0));
            main.put(p, new Entry("minecraft:stone", 1, ramp, null, src.bind(p, ramp)));
        }
        var other = new Entry("minecraft:oak_planks", 3, ramp, null, src.bind(left, ramp));
        files.save(Map.of(a, Map.of(left, other), b, main));
        assert files.load(a).get(left).surface().source().equals(src);
        assert files.load(b).equals(main);
        for (int i = 0; i < 8; i++) main.remove(origin.plus(new V(5, i, 0)));
        String index = Mpd.region(b, main);
        assert Mpd.readRegion(b, index).equals(main);
        assert index.lines().filter(line -> line.startsWith("0 CM_SURFACE_1 ")).count() == 1;
        var lines = index.lines().filter(line -> line.startsWith("0 CM_SURFACE_1 ")).toList();
        String bad = index.replace(lines.get(0), "0 CM_SURFACE_1 invalid");
        assert Mpd.readRegion(b, bad).values().stream()
                .allMatch(x -> x.surface() == null && x.design().equals(ramp));
        var stale = main.get(origin).surface();
        main.put(origin, new Entry("minecraft:stone", 2, Design.CUBE, null, stale));
        var updated = Mpd.readRegion(b, Mpd.region(b, main));
        assert updated.get(origin).surface() == null
                && updated.get(origin).design().equals(Design.CUBE);
        assert updated.get(origin.plus(V.X)).surface() != null;
        var clean =
                Mpd.region(b, Map.of(origin, new Entry("minecraft:stone", 2, Design.CUBE, null)));
        assert Mpd.readRegion(b, clean + lines.get(0) + "\r\n").get(origin).surface() == null;
        main.clear();
        for (int i = 0; i < 2; i++) {
            V p = origin.plus(new V(i * 31, i * 31, 0));
            main.put(p, new Entry("minecraft:stone", 1, ramp, null, src.bind(p, ramp)));
        }
        files.save(Map.of(b, main));
        assert files.load(b).equals(main);
        files.save(Map.of(a, Map.of(), b, Map.of()));
        assert files.load(a).isEmpty() && files.load(b).isEmpty();
        assert !Mpd.region(b, Map.of()).contains("CM_SURFACE_");
        Face longFace = Face.of(List.of(V.ZERO, new V(4096, 0, 0), new V(4096, 0, 1), V.Z), true);
        var wide = Surface.create(origin, longFace, Surface.Kind.CUT);
        main.clear();
        for (int i = 0; i < 512; i++) {
            V p = origin.plus(new V(i, 0, 0));
            main.put(p, new Entry("minecraft:stone", 1, ramp, null, wide.bind(p, ramp)));
        }
        String extended = Mpd.region(b, main);
        assert extended.contains("CM_SURFACE_2 ");
        assert Mpd.readRegion(b, extended).equals(main);
        files.save(Map.of(b, main));
        assert files.load(b).equals(main);
        var patch = new io.finty.curvemeow.sync.VolumePatch(List.of(longFace), new V(2500, .5, .5));
        assert io.finty.curvemeow.sync.VolumePatch.decode(patch.encode()).equals(patch);
        var box = Body.box(V.ZERO, new V(160, 1, 1));
        Face cut =
                Face.of(
                                List.of(
                                        new V(0, .5, 0),
                                        new V(160, .5, 0),
                                        new V(160, .5, 1),
                                        new V(0, .5, 1)),
                                true)
                        .with(8, new V(80, .625, .5));
        var opts = box.choices(false, List.of(cut));
        assert opts.size() == 2;
        for (var option : opts) {
            var divided =
                    io.finty.curvemeow.modeling.BodyPartition.indexed(
                            option.result(), new V(-11, -4, 13));
            assert divided.cells().size() == 160;
            assert divided.sources().size() == 160;
        }
        main.clear();
        for (int i = 0; i < 512; i++) {
            V p = origin.plus(new V(i % 16, i / 256, i / 16 % 16));
            main.put(p, new Entry("minecraft:stone", 1, ramp, null, wide.bind(p, ramp)));
        }
        assert Mpd.readRegion(b, Mpd.region(b, main)).equals(main);
        var xyz = Body.box(V.ZERO, new V(21, 3, 3));
        var result = io.finty.curvemeow.modeling.BodyPartition.indexed(xyz, new V(-15, -1, 15));
        assert result.cells().size() == 189;
        assert result.cells().values().stream().allMatch(mesh -> mesh == Mesh.CUBE);
        PathChecks.run();
        RenderChecks.run();
        System.out.println("SURFACE STORAGE PASS");
    }
}
