package io.finty.curvemeow.sync;

import io.finty.curvemeow.decoration.Decal;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Surface;

import java.io.*;
import java.util.*;

/**
 * Server snapshots only. Preserve edit handles, triangle order and the original fixed-point grid.
 */
public final class ModelBinary {
    private ModelBinary() {}

    public static final int LIMIT = 4 << 20;

    public static byte[] encode(Design design) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            writeForm(out, design.shape());
            out.writeByte(design.history().size());
            for (var step : design.history()) {
                out.writeBoolean(step.add());
                writePoint(out, step.seed());
                writeForm(out, step.patch());
            }
            out.writeByte(design.decals().size());
            for (var d : design.decals()) {
                out.writeShort(design.shape().mesh().triangles().indexOf(d.anchor()));
                out.writeBoolean(d.back());
                out.writeByte(d.axis());
                writePoint(out, d.origin());
                out.writeUTF(d.style().material());
                out.writeByte(d.style().outline().size());
                for (var p : d.style().outline()) writePoint(out, p);
            }
            if (bytes.size() > LIMIT) throw new IOException("Oversized model");
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Design decode(byte[] bytes) throws IOException {
        if (bytes.length > LIMIT) throw new IOException("Oversized model");
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        var shape = readForm(in);
        var steps = new ArrayList<Design.Step>();
        int count = in.readUnsignedByte();
        if (count > 128) throw new IOException("Invalid history length");
        for (int i = 0; i < count; i++) {
            boolean add = in.readBoolean();
            var seed = readPoint(in);
            steps.add(new Design.Step(add, readForm(in), seed));
        }
        var decals = new ArrayList<Decal>();
        count = in.readUnsignedByte();
        if (count > Decal.LIMIT) throw new IOException("Invalid decal count");
        for (int i = 0; i < count; i++) {
            var anchor = shape.mesh().triangles().get(in.readUnsignedShort());
            boolean back = in.readBoolean();
            int axis = in.readUnsignedByte();
            var origin = readPoint(in);
            var material = in.readUTF();
            var outline = new ArrayList<V>();
            int n = in.readUnsignedByte();
            if (n > Decal.POINTS) throw new IOException("Invalid decal outline");
            for (int j = 0; j < n; j++) outline.add(readPoint(in));
            decals.add(new Decal(anchor, back, axis, origin, new Decal.Style(material, outline)));
        }
        if (in.available() != 0) throw new IOException("Trailing geometry");
        return new Design(shape, steps, decals);
    }

    // Global controls may be far outside the local unit cube. Never cast them to floats.
    private static void writePoint(DataOutput out, V p) throws IOException {
        out.writeDouble(p.x());
        out.writeDouble(p.y());
        out.writeDouble(p.z());
    }

    private static V readPoint(DataInput in) throws IOException {
        return new V(in.readDouble(), in.readDouble(), in.readDouble());
    }

    private static void writeFace(DataOutput out, Face face) throws IOException {
        out.writeByte(face.minDiv());
        out.writeByte(face.nodes().size());
        for (var node : face.nodes()) {
            out.writeBoolean(node != null);
            if (node != null) writePoint(out, node);
        }
    }

    private static Face readFace(DataInput in) throws IOException {
        int div = in.readUnsignedByte(), size = in.readUnsignedByte();
        if (size > 9) throw new IOException("Too many controls");
        var nodes = new ArrayList<V>();
        for (int i = 0; i < size; i++) nodes.add(in.readBoolean() ? readPoint(in) : null);
        return new Face(nodes, div);
    }

    public static void writeSurface(DataOutput out, Surface s) throws IOException {
        out.writeLong(s.id().getMostSignificantBits());
        out.writeLong(s.id().getLeastSignificantBits());
        writePoint(out, s.origin());
        writeFace(out, s.face());
        out.writeUTF(s.kind().name());
    }

    public static Surface readSurface(DataInput in) throws IOException {
        return new Surface(
                new UUID(in.readLong(), in.readLong()),
                readPoint(in),
                readFace(in),
                Surface.Kind.valueOf(in.readUTF()));
    }

    private static void writeForm(DataOutput out, Form form) throws IOException {
        var mesh = form.mesh();
        out.writeBoolean(mesh.solid());
        out.writeInt(mesh.thickness());
        var points = new LinkedHashMap<V, Integer>();
        var indices = new HashMap<Tri, Integer>();
        var tris = mesh.triangles();
        for (int i = 0; i < tris.size(); i++) {
            var t = tris.get(i);
            for (var p : t.points()) points.putIfAbsent(p, points.size());
            indices.put(t, i);
        }
        out.writeShort(points.size());
        for (var p : points.keySet()) out.writeLong(p.pack());
        out.writeShort(tris.size());
        for (var t : tris) for (var p : t.points()) out.writeShort(points.get(p));
        out.writeShort(form.parts().size());
        for (var part : form.parts()) {
            writeFace(out, part.face());
            out.writeBoolean(part.delta() != null);
            if (part.delta() != null) writePoint(out, part.delta());
            out.writeShort(part.triangles().size());
            for (var t : part.triangles()) out.writeShort(indices.get(t));
        }
    }

    private static Form readForm(DataInputStream in) throws IOException {
        boolean solid = in.readBoolean();
        int thickness = in.readInt(), size = in.readUnsignedShort();
        if (size > 3 * 8192 || size * 8 > in.available())
            throw new IOException("Invalid vertex table");
        var points = new V[size];
        for (int i = 0; i < size; i++) points[i] = V.unpack(in.readLong());
        int count = in.readUnsignedShort();
        if (count > (solid ? 2048 : 8192)) throw new IOException("Invalid triangles");
        var tris = new ArrayList<Tri>(count);
        for (int i = 0; i < count; i++)
            tris.add(
                    new Tri(
                            points[in.readUnsignedShort()],
                            points[in.readUnsignedShort()],
                            points[in.readUnsignedShort()]));
        var parts = new ArrayList<Form.Part>();
        int groups = in.readUnsignedShort(), remaining = count;
        if (groups > count) throw new IOException("Too many parts");
        for (int i = 0; i < groups; i++) {
            var face = readFace(in);
            var delta = in.readBoolean() ? readPoint(in) : null;
            int n = in.readUnsignedShort();
            if (n == 0 || (remaining -= n) < 0) throw new IOException("Invalid part size");
            var part = new ArrayList<Tri>(n);
            for (int j = 0; j < n; j++) part.add(tris.get(in.readUnsignedShort()));
            parts.add(new Form.Part(face, delta, part));
        }
        return new Form(new Mesh(tris, solid, thickness), parts);
    }
}
