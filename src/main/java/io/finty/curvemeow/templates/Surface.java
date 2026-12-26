package io.finty.curvemeow.templates;

import io.finty.curvemeow.geometry.*;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;

/**
 * An immutable source, never a reconstruction recipe. Nodes use block units relative to an integer
 * world origin. Only explicitly linked cells belong to this surface.
 */
public record Surface(UUID id, V origin, Face face, Kind kind) {
    public enum Kind {
        SHEET,
        CUT,
        ADD,
        PROFILE
    }

    public Surface {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
        if (!origin.equals(origin.floor()) || origin.len() > 43000100)
            throw new IllegalArgumentException("Invalid surface origin");
        for (var p : face.nodes())
            if (p != null && (p.len() > 128 || !p.equals(p.snap())))
                throw new IllegalArgumentException("Invalid surface node");
    }

    public static Surface create(V origin, Face face, Kind kind) {
        return new Surface(UUID.randomUUID(), origin, face, kind);
    }

    public Binding bind(V position, Design design) {
        return new Binding(this, position, geometry(design.shape().mesh()));
    }

    /** A position and a geometry digest prevent accidental reuse after a move or reshaping. */
    public record Binding(Surface source, V position, UUID signature) {
        public Binding {
            Objects.requireNonNull(signature);
            if (!position.floor().equals(position) || position.minus(source.origin).len() > 64)
                throw new IllegalArgumentException("Invalid surface member");
        }

        public boolean matches(V position, Design design) {
            return this.position.equals(position)
                    && signature.equals(geometry(design.shape().mesh()));
        }
    }

    // MPD may reorder bound and unbound triangles. Keep orientation and multiplicity, but
    // exclude material, decals, group membership and transaction revisions.
    private static UUID geometry(Mesh mesh) {
        var ordered = new ArrayList<>(mesh.triangles());
        ordered.sort(Comparator.comparing(Tri::a).thenComparing(Tri::b).thenComparing(Tri::c));
        var data = ByteBuffer.allocate(5 + 24 * ordered.size());
        data.put((byte) (mesh.solid() ? 1 : 0)).putInt(mesh.thickness());
        for (var t : ordered)
            data.putLong(t.a().pack()).putLong(t.b().pack()).putLong(t.c().pack());
        try {
            var digest = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(data.array()));
            return new UUID(digest.getLong(), digest.getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
