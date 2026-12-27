package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.collision.*;
import io.finty.curvemeow.collision.Hull.Box;
import io.finty.curvemeow.geometry.*;

import java.util.*;

final class MotionChecks {
    public static void main(String[] args) {
        run();
    }

    static void run() {
        redirectedSweep();
        initialOverlap();
        wallMatrix();
        curvedWalls();
        slopeMatrix();
        System.out.println("MOTION PASS");
    }

    // No initial horizontal input. Hitting the sloped underside redirects the box
    // toward a wall beyond the first query. The query has to follow that new ray.
    private static void redirectedSweep() {
        var roof =
                new Hull(
                        new Mesh(
                                Mesh.RAMP.triangles().stream()
                                        .map(t -> t.map(p -> new V(p.x(), 1 - p.y(), p.z())).flip())
                                        .toList(),
                                true,
                                0));
        var slope = new Motion.Obstacle(V.ZERO, roof);
        var wall = new Box(new V(-1.12, -2, -1), new V(-.12, 2, 2));
        var b = new Box(new V(-.1, -1.3, .2), new V(.5, .5, .8));
        var area = new Box(new V(-.101, -2, 0), new V(1, 2, 1));
        var queries = new ArrayList<Box>();
        var motion =
                new Motion(
                        area,
                        new Motion.Candidates(List.of(slope), List.of()),
                        bounds -> {
                            queries.add(bounds);
                            return new Motion.Candidates(
                                    List.of(slope),
                                    bounds.touches(wall) ? List.of(wall) : List.of());
                        });
        var result = motion.move(b, V.Y.mul(.2), false);
        near(result.x(), -.02);
        near(result.y(), .02);
        ok(!queries.isEmpty() && queries.get(0).touches(wall));
        ok(!roof.overlaps(b.move(result)));
    }

    private static void initialOverlap() {
        var wall = new Box(V.ZERO, V.ONE);
        for (int axis = 0; axis < 3; axis++)
            for (int sign : new int[] {-1, 1}) {
                V n = V.AXES.get(axis).mul(sign);
                V along = V.AXES.get((axis + 1) % 3).mul(.1);
                for (double depth : new double[] {1e-7, .001, .03}) {
                    V center = V.ONE.mul(.5).plus(n.mul(.8 - depth));
                    Box body = new Box(center.minus(V.ONE.mul(.3)), center.plus(V.ONE.mul(.3)));
                    ok(Hull.againstBox(body, n.mul(.1), wall) == null);
                    ok(Hull.againstBox(body, along, wall) == null);
                    var inward = Hull.againstBox(body, n.mul(-.1), wall);
                    ok(inward != null && inward.time() == 0 && inward.normal().equals(n));
                    var meshHit = new Hull(Mesh.CUBE).sweep(body, n.mul(-.1));
                    ok(meshHit != null && meshHit.time() == 0 && meshHit.normal().equals(n));
                }
            }
        var body = new Box(new V(-.22, 0, .43), new V(.38, 1.8, 1.03));
        var scene = new Motion(List.of(), List.of(new Box(V.Z, new V(1, 2, 2))));
        near(scene.move(body, new V(.1, 0, .1), false).minus(V.X.mul(.1)).len(), 0);
        near(scene.move(body, new V(0, 0, -.1), false).z(), -.1);
        var wedge =
                new Hull(
                        new Mesh(
                                Mesh.RAMP.triangles().stream()
                                        .map(t -> t.map(p -> new V(p.x(), p.z(), p.y())).flip())
                                        .toList(),
                                true,
                                0));
        var embedded = body.move(V.X.mul(.08));
        ok(wedge.overlaps(embedded));
        ok(wedge.sweep(embedded, V.X.mul(-.1)) == null);
        ok(wedge.sweep(embedded, V.Y.mul(.1)) == null);
        var slide =
                new Motion(List.of(new Motion.Obstacle(V.ZERO, wedge)), List.of())
                        .move(embedded, V.X.mul(.1), false);
        near(slide.x(), .05);
        near(slide.z(), .05);
    }

    private record Facing(int rotation, boolean mirror) {
        V direction(V v) {
            if (mirror) v = new V(-v.x(), v.y(), v.z());
            for (int i = 0; i < rotation; i++) v = new V(-v.z(), v.y(), v.x());
            return v;
        }

        V point(V v) {
            V center = V.ONE.mul(.5);
            return direction(v.minus(center)).plus(center);
        }

        Box box(Box b) {
            V a = point(b.lo()), z = point(b.hi());
            return new Box(a.min(z), a.max(z));
        }

        Hull hull(Mesh source) {
            return new Hull(
                    new Mesh(
                            source.triangles().stream()
                                    .map(t -> (mirror ? t.flip() : t).map(this::point))
                                    .toList(),
                            source.solid(),
                            source.thickness()));
        }
    }

    private static void wallMatrix() {
        int count = 0;
        for (double k : new double[] {.25, .5, .75, 1, 4. / 3, 2, 4}) {
            double a = Math.min(1, 1 / k), b = Math.min(1, k);
            double x0 = (1 - a) / 2, z0 = (1 - b) / 2;
            // Side face z=z0+k*(x-x0) meets the leading corner at z=.38.
            double x = x0 + (.38 - z0) / k;
            var wedge =
                    new Mesh(
                            Mesh.RAMP.triangles().stream()
                                    .map(
                                            t ->
                                                    t.map(
                                                                    p ->
                                                                            new V(
                                                                                    x0 + p.x() * a,
                                                                                    p.z(),
                                                                                    z0 + p.y() * b))
                                                            .flip())
                                    .toList(),
                            true,
                            0);
            var panel =
                    Face.of(
                            List.of(
                                    new V(x0, 0, z0),
                                    new V(x0 + a, 0, z0 + b),
                                    new V(x0 + a, 1, z0 + b),
                                    new V(x0, 1, z0)),
                            false);
            var sheet = new Mesh(panel.tessellate(8), false, 0);
            for (int i = 0; i < 8; i++) {
                Facing f = new Facing(i % 4, i >= 4);
                for (Mesh m : List.of(wedge, sheet)) {
                    Hull slope = f.hull(m), neighbor = f.hull(Mesh.RAMP);
                    for (V at :
                            List.of(V.ZERO, new V(-512, -60, 15), new V(27654321, 72, -19343210))) {
                        var body =
                                f.box(new Box(new V(x - .6, 0, .38), new V(x, 1.8, .98))).move(at);
                        var wall = f.box(new Box(new V(-1, 0, 1), new V(2, 2, 2))).move(at);
                        var ground = new Box(new V(-2, -1, -2), new V(3, 0, 3)).move(at);
                        var slant = new Motion.Obstacle(at, slope);
                        var adjacent = new Motion.Obstacle(at.plus(f.direction(V.Z)), neighbor);
                        for (boolean meshWall : List.of(false, true)) {
                            var scene =
                                    meshWall
                                            ? new Motion(List.of(slant, adjacent), List.of(ground))
                                            : new Motion(List.of(slant), List.of(ground, wall));
                            for (double speed : new double[] {.2, .45, 2.5}) {
                                String context =
                                        "k="
                                                + k
                                                + " f="
                                                + i
                                                + " at="
                                                + at
                                                + " sheet="
                                                + !m.solid()
                                                + " meshWall="
                                                + meshWall
                                                + " speed="
                                                + speed;
                                V delta =
                                        scene.move(body, f.direction(new V(speed, -.08, 0)), true);
                                V expected = f.direction(new V(.02 / k, 0, .02));
                                if (delta.minus(expected).len() > 1e-7)
                                    throw new AssertionError(
                                            context + " expected " + expected + " got " + delta);
                                Box pos = body.move(delta);
                                for (int tick = 0; tick < 12; tick++) {
                                    if (slope.overlaps(pos.move(at.mul(-1)))
                                            || neighbor.overlaps(
                                                    pos.move(adjacent.origin().mul(-1))))
                                        throw new AssertionError(
                                                "penetrated " + context + " tick " + tick);
                                    V push =
                                            scene.move(pos, f.direction(new V(.1, -.08, .1)), true);
                                    if (push.len() > 1e-7)
                                        throw new AssertionError("drift " + context + " " + push);
                                    pos = pos.move(push);
                                }
                                count++;
                            }
                        }
                    }
                }
            }
        }
        System.out.println("SIDE SLIDE PASS " + count);
    }

    private static void curvedWalls() {
        for (double bulge : new double[] {-.0625, .0625}) {
            var face =
                    Face.of(List.of(V.ZERO, new V(1, 0, 1), V.ONE, V.Y), true)
                            .with(4, new V(.5, 0, .5 + bulge))
                            .with(6, new V(.5, 1, .5 + bulge))
                            .with(8, new V(.5, .5, .5 + bulge));
            var mesh = new Mesh(face.tessellate(16), false, 0);
            for (int i = 0; i < 8; i++) {
                var f = new Facing(i % 4, i >= 4);
                var curve = f.hull(mesh);
                double z = .25 + .75 * bulge;
                Box pos = f.box(new Box(new V(-.35, 0, z), new V(.25, 1.8, z + .6)));
                var wall = f.box(new Box(new V(-1, 0, 1), new V(2, 2, 2)));
                var scene = new Motion(List.of(new Motion.Obstacle(V.ZERO, curve)), List.of(wall));
                double progress = 0;
                for (int tick = 0; tick < 20; tick++) {
                    var input = f.direction(new V(.1, 0, 0));
                    var move = scene.move(pos, input, false);
                    pos = pos.move(move);
                    near(move.y(), 0);
                    progress += move.dot(f.direction(V.Z));
                    if (progress > .4 - z + 1e-7 || curve.overlaps(pos))
                        throw new AssertionError("curve crossed " + bulge + " " + i + " " + tick);
                }
                near(progress, .4 - z);
                V away = f.direction(new V(-.05, 0, -.01));
                near(scene.move(pos, away, false).minus(away).len(), 0);
            }
        }
        System.out.println("CURVED SLIDE PASS");
    }

    private static void slopeMatrix() {
        int count = 0;
        for (int i = 0; i < 4; i++) {
            var f = new Facing(i, false);
            for (double rise : new double[] {.25, .5, .75, 1}) {
                Mesh ramp =
                        new Mesh(
                                Mesh.RAMP.triangles().stream()
                                        .map(t -> t.map(v -> new V(v.x(), v.y() * rise, v.z())))
                                        .toList(),
                                true,
                                0);
                var surface =
                        Face.of(List.of(V.ZERO, V.Z, new V(1, rise, 1), new V(1, rise, 0)), false);
                for (Mesh m : List.of(ramp, new Mesh(surface.tessellate(8), false, 0))) {
                    Hull slope = f.hull(m);
                    var slopes = List.of(new Motion.Obstacle(V.ZERO, slope));
                    var scene = new Motion(slopes, List.of());
                    Box start =
                            f.box(
                                    new Box(
                                            new V(-.475, rise * .125, .2),
                                            new V(.125, rise * .125 + 1.8, .8)));
                    var foot = start;
                    for (int sign : new int[] {1, -1})
                        for (int j = 0; j < 6; j++) {
                            V part =
                                    scene.move(
                                            foot, f.direction(new V(sign * .125, -.08, 0)), true);
                            V expected = f.direction(new V(sign * .125, sign * .125 * rise, 0));
                            if (part.minus(expected).len() > 1e-7)
                                throw new AssertionError(
                                        "slope "
                                                + i
                                                + " rise="
                                                + rise
                                                + " solid="
                                                + m.solid()
                                                + " direction="
                                                + sign
                                                + " step="
                                                + j
                                                + " got "
                                                + part
                                                + " expected "
                                                + expected);
                            foot = foot.move(part);
                            ok(!slope.overlaps(foot));
                        }
                    near(foot.lo().minus(start.lo()).len(), 0);
                    near(scene.move(start, V.Y.mul(.42), true).y(), .42);
                    near(scene.move(start.move(V.Y.mul(4)), V.Y.mul(-8), false).y(), -4);
                    var low = new Box(new V(-2, start.hi().y() + .05, -2), new V(3, 4, 3));
                    var blocked =
                            new Motion(slopes, List.of(low))
                                    .move(start, f.direction(new V(.32, -.08, 0)), true);
                    near(blocked.y(), .05);
                    near(blocked.dot(f.direction(V.X)), .05 / rise);
                    count++;
                }
            }
            var steep =
                    f.hull(
                            new Mesh(
                                    Mesh.RAMP.triangles().stream()
                                            .map(t -> t.map(v -> new V(.5 * v.x(), v.y(), v.z())))
                                            .toList(),
                                    true,
                                    0));
            var scene = new Motion(List.of(new Motion.Obstacle(V.ZERO, steep)), List.of());
            var base = f.box(new Box(new V(-.475, .25, .2), new V(.125, 2.05, .8)));
            V advance = f.direction(new V(.2, -.08, 0));
            ok(!scene.canStep(base, advance));
            near(scene.move(base, advance, true).len(), 0);
        }
        System.out.println("SLOPE PASS " + count);
    }
}
