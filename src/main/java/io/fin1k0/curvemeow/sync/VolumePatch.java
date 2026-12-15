package io.fin1k0.curvemeow.sync;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.nio.ByteBuffer;
import java.util.*;

/** Only the proposed patch and interior pick travel upstream. Never accept baked cells. */
public record VolumePatch(List<Face> faces, V seed) {
    public VolumePatch {
        faces = List.copyOf(faces);
    }

    private static void put(ByteBuffer b, V p) {
        for (int i = 0; i < 3; i++) b.putInt(Math.toIntExact(Math.round(p.get(i) * V.S)));
    }

    private static V point(ByteBuffer b) {
        return new V(b.getInt(), b.getInt(), b.getInt()).mul(1.0 / V.S);
    }

    public String encode() {
        var b = ByteBuffer.allocate(8192);
        put(b, seed);
        b.put((byte) faces.size());
        for (var f : faces) {
            b.put((byte) f.nodes().size());
            b.put((byte) f.minDiv());
            for (V p : f.nodes()) {
                b.put((byte) (p == null ? 0 : 1));
                if (p != null) put(b, p);
            }
        }
        return Base64.getEncoder().encodeToString(Arrays.copyOf(b.array(), b.position()));
    }

    public static VolumePatch decode(String text) {
        if (text.length() > 11000) throw new Problem("edit.limit");
        ByteBuffer b = ByteBuffer.wrap(Base64.getDecoder().decode(text));
        V seed = point(b);
        int count = b.get();
        if (count < 1 || count > 64) throw new Problem("geometry.count");
        List<Face> faces = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int n = b.get(), div = b.get();
            if (n < 3 || n > 9) throw new Problem("geometry.nodes");
            List<V> nodes = new ArrayList<>();
            for (int j = 0; j < n; j++) nodes.add(b.get() == 0 ? null : point(b));
            faces.add(new Face(nodes, div));
        }
        if (b.hasRemaining()) throw new Problem("edit.targets");
        return new VolumePatch(faces, seed);
    }
}
