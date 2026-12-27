package verify;

import io.finty.curvemeow.decoration.Decal;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.BodyPartition;
import io.finty.curvemeow.render.SectionGeometry;
import io.finty.curvemeow.sync.ModelBinary;
import io.finty.curvemeow.templates.*;

import net.minecraft.core.BlockPos;

import java.io.*;
import java.util.*;

class RenderChecks {
    static String original;

    static void run() throws Exception {
        for (int base : new int[] {0, -29000000}) {
            var origin = new V(base, -39, base);
            var face =
                    Face.of(
                                    List.of(
                                            new V(0, .5, 0),
                                            new V(160, .5, 0),
                                            new V(160, .5, 1),
                                            new V(0, .5, 1)),
                                    true)
                            .with(8, new V(80, .625, .5));
            var source = Surface.create(origin, face, Surface.Kind.CUT);
            var buf = new ByteArrayOutputStream();
            ModelBinary.writeSurface(new DataOutputStream(buf), source);
            assert ModelBinary.readSurface(
                            new DataInputStream(new ByteArrayInputStream(buf.toByteArray())))
                    .equals(source);
            var body =
                    Body.box(V.ZERO, new V(160, 1, 1))
                            .choices(false, List.of(face))
                            .get(0)
                            .result();
            var split = BodyPartition.indexed(body, origin);
            int len = 0;
            var sections = new HashMap<Long, Map<BlockPos, SectionGeometry.Input>>();
            for (var entry : split.cells().entrySet()) {
                var d = new Design(new Form(entry.getValue()), List.of());
                var data = ModelBinary.encode(d);
                len += data.length;
                var at = origin.plus(entry.getKey());
                var read = ModelBinary.decode(data);
                assert d.equals(read) && source.bind(at, d).matches(at, read);
                var p = new BlockPos((int) at.x(), (int) at.y(), (int) at.z());
                sections.computeIfAbsent(SectionGeometry.section(p), k -> new HashMap<>())
                        .put(p, new SectionGeometry.Input(read, source.bind(at, d)));
            }
            assert sections.size() == 10;
            int faces = 0, vertices = 0;
            var seam = new HashMap<V, V>();
            int matches = 0;
            var comparison = new TreeMap<Integer, String>();
            for (var e : sections.entrySet()) {
                var geometry = SectionGeometry.build(e.getKey(), 23, e.getValue());
                assert geometry.cells().size() == 16
                        && geometry.coverage().cardinality() == 16
                        && geometry.patches().size() == 1;
                faces += geometry.mesh().triangles();
                vertices += geometry.mesh().vertices();
                for (var at : e.getValue().keySet()) {
                    var span = geometry.mesh().span(at);
                    assert span != null;
                    comparison.put(at.getX() - base, span.triangles().toString());
                    for (var t : span.triangles())
                        for (var v : List.of(t.a(), t.b(), t.c())) {
                            assert Math.abs(v.normal().sq() - 1) < 1e-7;
                            var pt = v.position().minus(span.offset()).local();
                            if ((pt.x() == 0 || pt.x() == 1)
                                    && Math.abs(v.normal().y()) > .94
                                    && pt.y() > .1
                                    && pt.y() < .9) {
                                var key = pt.plus(new V(at.getX() - base, 0, 0));
                                var old = seam.putIfAbsent(key, v.normal());
                                if (old != null) {
                                    assert old.dot(v.normal()) > .9999 : old + " " + v.normal();
                                    matches++;
                                }
                            }
                        }
                }
                var entries = new HashMap<>(e.getValue());
                var p = entries.keySet().iterator().next();
                var input = entries.get(p);
                entries.put(p, new SectionGeometry.Input(Design.CUBE, input.binding()));
                var excluded = SectionGeometry.build(e.getKey(), 24, entries);
                assert excluded.owner(p) == null && excluded.coverage().cardinality() == 15;
                assert geometry.owner(p) != null && geometry.revision() == 23;
            }
            assert faces
                    < split.cells().values().stream().mapToInt(m -> m.triangles().size()).sum();
            assert matches > 0;
            if (base == 0) original = comparison.toString();
            else assert original.equals(comparison.toString());
            System.out.println(
                    "RENDER CHECK tris="
                            + faces
                            + " vertices="
                            + vertices
                            + " shared samples="
                            + matches);
            for (int x = -2; x <= 2; x++)
                for (int z = -2; z <= 2; z++) {
                    var p = new BlockPos(base + x, -32, base + z);
                    var k = SectionGeometry.section(p);
                    var org = net.minecraft.core.SectionPos.of(k).origin();
                    assert org.getX() == base + (x < 0 ? -16 : 0)
                            && org.getZ() == base + (z < 0 ? -16 : 0);
                    assert SectionGeometry.index(p) == (x & 15) + 16 * (z & 15);
                }
            System.out.println(
                    "RENDER CHECK section masks, holes and boundaries at " + base + " pass");
            var patch =
                    Form.patch(List.of(Face.of(List.of(V.ZERO, V.X, V.X.plus(V.Y), V.Y), true)));
            var design =
                    new Design(
                            patch,
                            List.of(new Design.Step(true, patch, V.ONE.mul(.5))),
                            List.of(
                                    Decal.of(
                                            patch.mesh().triangles().get(0),
                                            false,
                                            2,
                                            "#ff0000",
                                            List.of())));
            var binary = ModelBinary.encode(design);
            assert ModelBinary.decode(binary).equals(design);
            var block = new BlockPos(base, -39, base);
            var sheet = Surface.create(origin, patch.parts().get(0).face(), Surface.Kind.SHEET);
            var col =
                    SectionGeometry.build(
                            SectionGeometry.section(block),
                            1,
                            Map.of(
                                    block,
                                    new SectionGeometry.Input(design, sheet.bind(origin, design))));
            assert col.mesh().span(block).triangles().stream()
                    .anyMatch(t -> "#FF0000".equals(t.paint()));
            assert col.mesh().triangles() == patch.mesh().triangles().size() * 2;
            var half = new Design(new Form(Mesh.box(V.ZERO, new V(1, .5, 1))), List.of());
            var input = new HashMap<BlockPos, SectionGeometry.Input>();
            for (int i = 0; i < 3; i++) {
                var at = block.east(i);
                input.put(
                        at,
                        new SectionGeometry.Input(
                                half, source.bind(origin.plus(V.X.mul(i)), half)));
            }
            var full = SectionGeometry.build(SectionGeometry.section(block), 1, input);
            assert full.mesh().triangles() == 28 : full.mesh().triangles();
            input.remove(block.east());
            var hole = SectionGeometry.build(SectionGeometry.section(block), 2, input);
            assert hole.mesh().triangles() == 24;

            try {
                ModelBinary.decode(Arrays.copyOf(binary, binary.length - 1));
                throw new AssertionError();
            } catch (IOException ok) {
            }
            System.out.println(
                    "BINARY PASS origin="
                            + origin
                            + " cells="
                            + split.cells().size()
                            + " bytes="
                            + len);
        }
    }
}
