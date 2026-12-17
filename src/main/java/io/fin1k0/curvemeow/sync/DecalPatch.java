package io.fin1k0.curvemeow.sync;

import io.fin1k0.curvemeow.decoration.*;
import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only the user's pick, material and outline travel upstream. */
public final class DecalPatch {
    public static String encode(Stroke s) {
        var b = ByteBuffer.allocate(1024);
        put(b, s.cell());
        for (V p : s.anchor().points()) b.putLong(p.pack());
        b.put((byte) (s.back() ? 1 : 0)).putLong(s.hit().pack()).put((byte) s.points().size());
        for (V p : s.points()) put(b, p);
        byte[] id = s.material().getBytes(StandardCharsets.UTF_8);
        if (id.length > 256) throw new Problem("decal.data");
        b.put(id);
        return Base64.getEncoder().encodeToString(Arrays.copyOf(b.array(), b.position()));
    }

    private static void put(ByteBuffer b, V p) {
        for (int i = 0; i < 3; i++) b.putInt(Math.toIntExact(Math.round(p.get(i) * V.S)));
    }

    private static V read(ByteBuffer b) {
        return new V(b.getInt(), b.getInt(), b.getInt()).mul(1.0 / V.S);
    }

    public static Stroke decode(String text) {
        if (text.length() > 1400) throw new Problem("decal.data");
        try {
            var b = ByteBuffer.wrap(Base64.getDecoder().decode(text));
            V cell = read(b);
            Tri anchor =
                    new Tri(V.unpack(b.getLong()), V.unpack(b.getLong()), V.unpack(b.getLong()));
            byte side = b.get();
            V hit = V.unpack(b.getLong());
            int count = b.get();
            if (side < 0 || side > 1 || count < 0 || count > Decal.POINTS)
                throw new Problem("decal.data");
            var points = new ArrayList<V>();
            for (int i = 0; i < count; i++) points.add(read(b));
            return new Stroke(
                    cell,
                    anchor,
                    side == 1,
                    hit,
                    StandardCharsets.UTF_8.decode(b).toString(),
                    points);
        } catch (BufferUnderflowException | IllegalArgumentException invalid) {
            throw new Problem("decal.data");
        }
    }
}
