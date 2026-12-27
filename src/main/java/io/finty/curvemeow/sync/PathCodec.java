package io.finty.curvemeow.sync;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.PathSelection;
import io.finty.curvemeow.forge.PathSelection.Profile;

import net.minecraft.core.BlockPos;

import java.nio.*;
import java.util.*;

/** Transmit only ordered nodes and dimensions. The server recomputes membership. */
public final class PathCodec {
    private PathCodec() {}

    private static final int HEADER = 1 + 4 * 4 + 8;
    // Leave room for an edit patch inside a two MiB request.
    public static final int MAX_POINTS = ((1 << 20) - HEADER) / Long.BYTES;

    public static String wrap(PathSelection path, String edit) {
        return path == null ? edit : "P!" + encode(path) + "!" + edit;
    }

    public static String encode(PathSelection path) {
        if (path.points().size() > MAX_POINTS) throw new Problem("edit.limit");
        var p = path.profile();
        var out = ByteBuffer.allocate(HEADER + 8 * path.points().size());
        out.put((byte) (p.shape() == PathSelection.Shape.TUBE ? 1 : 0));
        out.putInt(p.left())
                .putInt(p.right())
                .putInt(p.above())
                .putInt(p.below())
                .putDouble(p.radius());
        for (var point : path.points()) out.putLong(point.asLong());
        return Base64.getEncoder().encodeToString(out.array());
    }

    public static PathSelection decode(String text) {
        if (text.length() > ((1 << 20) + 2) / 3 * 4) throw new Problem("edit.limit");
        try {
            var in = ByteBuffer.wrap(Base64.getDecoder().decode(text));
            int mode = in.get();
            if (mode != 0 && mode != 1) throw new Problem("path.invalid");
            var profile =
                    new Profile(
                            mode == 0 ? PathSelection.Shape.COLUMN : PathSelection.Shape.TUBE,
                            in.getInt(),
                            in.getInt(),
                            in.getInt(),
                            in.getInt(),
                            in.getDouble());
            if (in.remaining() % 8 != 0 || in.remaining() / 8 > MAX_POINTS)
                throw new Problem("path.invalid");
            var points = new ArrayList<BlockPos>();
            while (in.hasRemaining()) points.add(BlockPos.of(in.getLong()));
            return new PathSelection(points, profile);
        } catch (BufferUnderflowException e) {
            throw new Problem("path.invalid");
        }
    }
}
