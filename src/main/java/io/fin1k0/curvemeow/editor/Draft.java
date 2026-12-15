package io.fin1k0.curvemeow.editor;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

/**
 * A draft is relative to the first selected cell. A completed face stays editable until accepted.
 */
public final class Draft {
    public enum Mode {
        CUT,
        ADD,
        SHEET
    }

    public static final List<Integer> RESOLUTIONS = List.of(2, 4, 8, 16);
    public static final int DEFAULT_GRID = 4;
    public Mode mode = Mode.CUT;
    public int corners = 4, grid = DEFAULT_GRID, node = -1;
    public boolean curved, project, across;
    public V cursor;
    public V extent = V.ONE;
    public List<V> axes;
    public final List<Face> faces = new ArrayList<>();
    public final List<V> points = new ArrayList<>();
    public Face active;

    // Moving a new face's midpoint may also edit earlier faces. Remember their
    // immutable values only for the additions that actually touched shared edges.
    private final Map<Integer, List<Face>> sharedBefore = new HashMap<>();

    public boolean multi() {
        return across;
    }

    public boolean locked() {
        return axes != null;
    }

    public void clear() {
        faces.clear();
        sharedBefore.clear();
        points.clear();
        active = null;
        unlock();
    }

    public void unlock() {
        axes = null;
        node = -1;
    }

    public void changeGrid(int dir) {
        int index = RESOLUTIONS.indexOf(grid);
        grid = RESOLUTIONS.get(Math.floorMod(index + dir, RESOLUTIONS.size()));
    }

    public void toggleCurve() {
        if (active != null) active = Face.of(active.nodes().subList(0, corners), !curved);
        curved = !curved;
        unlock();
    }

    public void selectNode() {
        if (active == null || !curved) throw new Problem("draft.corners");
        node = node < corners || node + 1 == active.nodes().size() ? corners : node + 1;
        cursor = active.point(node).snap();
        axes = null;
    }

    public void move(int axis, int sign, List<V> directions) {
        if (cursor == null) return;
        if (axes == null) axes = directions;
        V next = cursor.plus(axes.get(axis).mul((double) sign / grid)).snap();
        if (!multi()) next = next.max(V.ZERO).min(extent);
        if (next.len() > 20) throw new Problem("draft.range");
        if (node >= 0) {
            if (node < corners * 2) {
                Mesh.Edge shared =
                        new Mesh.Edge(
                                        active.point(node - corners),
                                        active.point((node + 1) % corners))
                                .key();
                for (int i = 0; i < faces.size(); i++) {
                    Face f = faces.get(i);
                    for (int j = 0; j < f.corners(); j++) {
                        if (!shared.equals(
                                new Mesh.Edge(f.point(j), f.point((j + 1) % f.corners())).key()))
                            continue;
                        if (f.minDiv() == 1) throw new Problem("draft.edge");
                        sharedBefore.computeIfAbsent(faces.size(), k -> new ArrayList<>(faces));
                        faces.set(i, f.with(j + f.corners(), next));
                    }
                }
            }
            active = active.with(node, next);
        }
        cursor = next;
    }

    public void select() {
        if (active != null) {
            if (faces.size() >= 64 || multi() && !faces.isEmpty())
                throw new Problem("draft.preview");
            faces.add(active);
            active = null;
            points.clear();
            unlock();
            return;
        }
        if (cursor == null) throw new Problem("draft.aim");
        if (points.contains(cursor)) throw new Problem("draft.duplicate");
        if (points.size() + 1 == corners) {
            var all = new ArrayList<>(points);
            all.add(cursor);
            // Keep points in click order for Backspace. Only the face uses boundary order.
            active = Face.of(corners == 4 ? QuadOrder.arrange(all, faces) : all, curved);
            if (curved)
                for (Face f : faces)
                    for (int j = 0; j < f.corners(); j++)
                        for (int i = 0; i < corners; i++) {
                            if (new Mesh.Edge(f.point(j), f.point((j + 1) % f.corners()))
                                            .key()
                                            .equals(
                                                    new Mesh.Edge(
                                                                    active.point(i),
                                                                    active.point((i + 1) % corners))
                                                            .key())
                                    && f.minDiv() > 1)
                                active = active.with(corners + i, f.nodes().get(f.corners() + j));
                        }
        }
        points.add(cursor);
        unlock();
    }

    public void reopen(Face f) {
        active = f;
        curved = f.minDiv() > 1;
        corners = f.corners();
        points.clear();
        points.addAll(f.nodes().subList(0, corners));
        unlock();
    }

    private void restoreShared() {
        var prior = sharedBefore.remove(faces.size());
        if (prior != null) {
            faces.clear();
            faces.addAll(prior);
        }
    }

    private void discardCurrent() {
        restoreShared();
        points.clear();
        active = null;
        unlock();
    }

    /** One local undo unit is a finished face, or one corner if still picking points. */
    public boolean undoAddition() {
        if (active != null) discardCurrent();
        else if (!points.isEmpty()) back();
        else if (!faces.isEmpty()) {
            faces.remove(faces.size() - 1);
            restoreShared();
            unlock();
        } else return false;
        return true;
    }

    /** Remove only draft geometry. Ray is in coordinates local to the selected cell. */
    public void erase(V eye, V ray) {
        if (!points.isEmpty() || active != null) {
            discardCurrent();
            return;
        }
        int index = -1;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = faces.size() - 1; i >= 0; i--) {
            Face face = faces.get(i);
            for (Tri t : face.tessellate(face.divisions())) {
                double hit = t.ray(eye, ray);
                if (hit < distance) {
                    distance = hit;
                    index = i;
                }
            }
        }
        if (index < 0) throw new Problem("tool.no_face");
        faces.remove(index);
        // Removing an earlier face must not bring it back when a later add is undone.
        sharedBefore.remove(index);
        for (int i = index; i < faces.size(); i++) {
            var prior = sharedBefore.remove(i + 1);
            if (prior != null) {
                prior.remove(index);
                sharedBefore.put(i, prior);
            }
        }
        unlock();
    }

    public void back() {
        unlock();
        if (!points.isEmpty()) {
            restoreShared();
            active = null;
            points.remove(points.size() - 1);
        } else if (!faces.isEmpty()) reopen(faces.remove(faces.size() - 1));
    }

    public static List<V> directions(V right, V up, V look) {
        int a = 0, b = 1;
        double best = -1;
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++)
                if (i != j) {
                    double score = Math.abs(right.get(i)) + Math.abs(up.get(j));
                    if (score > best) {
                        a = i;
                        b = j;
                        best = score;
                    }
                }
        int c = 3 - a - b;
        return List.of(
                V.AXES.get(a).mul(Math.copySign(1, right.get(a))),
                V.AXES.get(b).mul(Math.copySign(1, up.get(b))),
                V.AXES.get(c).mul(Math.copySign(1, look.get(c))));
    }

    public static V snap(V hit, V eye, int grid, Mesh mesh, boolean project, double radius) {
        V lo = hit.mul(grid).floor().mul(1.0 / grid);
        Set<V> candidates = new TreeSet<>();
        for (int i = 0; i < 8; i++)
            candidates.add(
                    lo.plus(new V(i & 1, (i >> 1) & 1, (i >> 2) & 1).mul(1.0 / grid))
                            .min(V.ONE)
                            .max(V.ZERO));
        V best = null;
        double score = Double.POSITIVE_INFINITY;
        V ray = hit.minus(eye);
        Tri face = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Tri t : mesh.triangles()) {
            double d = t.ray(eye, ray.mul(1.001));
            if (d < distance) {
                face = t;
                distance = d;
            }
            for (V v : t.points()) if (v.minus(hit).sq() < radius * radius) candidates.add(v);
        }
        for (V v : candidates) {
            V d = v.minus(eye);
            if (mesh.triangles().stream().anyMatch(t -> t.ray(eye, d) < .999999)) continue;
            double s = v.minus(hit).sq() + 1e-8 * d.cross(ray).sq();
            if (s < score) {
                best = v;
                score = s;
            }
        }
        if (project && face != null) {
            V projected =
                    best == null
                            ? hit
                            : best.minus(
                                    face.normal().mul(best.minus(face.a()).dot(face.normal())));
            if (projected.max(V.ZERO).min(V.ONE).equals(projected)) return projected.snap();
            return hit.snap();
        }
        return best;
    }
}
