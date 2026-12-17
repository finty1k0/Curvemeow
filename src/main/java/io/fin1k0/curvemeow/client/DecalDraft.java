package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.decoration.*;
import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.templates.Design;

import java.util.*;

/** Local outline and preview. The server receives the stroke, never the preview mesh. */
final class DecalDraft {
    enum Mode {
        FACE("decal.whole"),
        POLYGON("decal.custom"),
        ERASE("decal.erase");
        final String key;

        Mode(String key) {
            this.key = key;
        }
    }

    record View(Mode mode, String material, List<V> points, V cursor, List<Tri> fill) {}

    record Pick(V cell, Tri triangle, boolean back, V local, V point) {}

    final Mode mode;
    private final String material;
    private final List<V> points = new ArrayList<>();
    Pick first, cursor;
    private List<Tri> fill = List.of();
    private Problem invalid;

    DecalDraft(Mode mode, String material) {
        this.mode = mode;
        this.material = material;
    }

    boolean started() {
        return first != null;
    }

    View view() {
        return new View(
                mode, material, List.copyOf(points), cursor == null ? null : cursor.point, fill);
    }

    void click() {
        if (cursor == null) throw new Problem("decal.face");
        if (mode == Mode.POLYGON) {
            if (points.size() >= Decal.POINTS) throw new Problem("decal.limit");
            if (points.contains(cursor.point)) throw new Problem("decal.polygon");
            points.add(cursor.point);
            if (first == null) first = cursor;
        } else first = cursor;
    }

    void back() {
        if (!points.isEmpty()) points.remove(points.size() - 1);
        if (points.isEmpty()) first = null;
    }

    Stroke proposal() {
        if (invalid != null) throw invalid;
        if (fill.isEmpty()) throw new Problem("decal.face");
        return stroke();
    }

    private Stroke stroke() {
        if (first == null || mode == Mode.POLYGON && points.size() < 3)
            throw new Problem("decal.face");
        return new Stroke(first.cell, first.triangle, first.back, first.local, material, points);
    }

    void refresh(Map<V, Form> forms, Design design) {
        fill = List.of();
        invalid = null;
        if (first == null || mode == Mode.POLYGON && points.size() < 3) return;
        try {
            var stroke = stroke();
            List<Tri> triangles = new ArrayList<>();
            if (mode == Mode.ERASE) {

                var layer = stroke.pick(design.shape(), design.decals());
                for (var piece : SurfacePartition.bake(design.shape(), design.decals()))
                    if (piece.paint() == layer)
                        triangles.add(piece.triangle().map(first.cell::plus));
            } else {
                for (var placement : stroke.place(forms))
                    for (Tri t : placement.preview()) triangles.add(t.map(placement.cell()::plus));
            }
            fill = List.copyOf(triangles);
        } catch (Problem e) {
            invalid = e;
            throw e;
        }
    }
}
