package io.fin1k0.curvemeow.collision;

import static io.fin1k0.curvemeow.collision.Hull.*;

import io.fin1k0.curvemeow.geometry.V;

import java.util.List;
import java.util.function.Function;

/** Collision candidates are cached for one entity move, including its step attempts. */
public final class Motion {
    public record Candidates(List<Obstacle> meshes, List<Box> boxes) {}

    private final Function<Box, Candidates> collect;
    private Box coverage;
    private Candidates cached;

    public Motion(List<Obstacle> meshes, List<Box> boxes) {
        this(null, new Candidates(meshes, boxes), null);
    }

    public Motion(Box coverage, Candidates initial, Function<Box, Candidates> collect) {
        this.coverage = coverage;
        this.cached = initial;
        this.collect = collect;
    }

    private Candidates along(Box b, V d) {
        if (collect != null) {
            Box path = b.union(b.move(d));
            if (!coverage.contains(path)) {
                // Sliding against a tilted face can even turn vertical travel into lateral travel.
                // Only reuse a query when it covers the actual segment, including both endpoints.
                V pad = V.ONE.mul(.001);
                Box next = new Box(path.lo().minus(pad), path.hi().plus(pad));
                cached = collect.apply(next);
                coverage = next;
            }
        }
        return cached;
    }

    public record Obstacle(V origin, Hull hull) {}

    private Hit sweep(Box b, V d) {
        Hit first = null;
        Candidates candidates = along(b, d);
        for (Obstacle o : candidates.meshes)
            first = earlier(first, o.hull.sweep(b.move(o.origin.mul(-1)), d));
        for (Box target : candidates.boxes) first = earlier(first, Hull.againstBox(b, d, target));
        return first;
    }

    public boolean canStep(Box b, V wanted) {
        for (Obstacle o : along(b, wanted).meshes) {
            Hit hit = o.hull.sweep(b.move(o.origin.mul(-1)), wanted);
            if (hit != null && hit.normal().y() > EPS && hit.normal().y() < Math.sqrt(.5) - EPS)
                return false;
        }
        return true;
    }

    public V move(Box b, V wanted, boolean grounded) {
        V done = V.ZERO, d = wanted;
        boolean walk = grounded && wanted.y() <= 0;
        for (int i = 0; i < 6 && d.sq() > 1e-18; i++) {
            Hit hit = sweep(b.move(done), d);
            if (hit == null) {
                done = done.plus(d);
                break;
            }
            done = done.plus(d.mul(hit.time()));
            d = d.mul(1 - hit.time());
            V n = hit.normal();
            if (n.y() >= Math.sqrt(.5) - EPS) {
                walk |= wanted.y() <= 0;
                d = d.minus(V.Y.mul(d.dot(n) / n.y()));
            } else {
                if (n.y() > 0 && d.y() <= 0) n = new V(n.x(), 0, n.z()).unit();
                d = d.minus(n.mul(Math.min(0, d.dot(n))));
            }
        }
        if (walk) {
            V down = V.Y.mul(-Math.min(.6, Math.hypot(done.x(), done.z()) + .001));
            Hit support = sweep(b.move(done), down);
            if (support != null && support.normal().y() >= Math.sqrt(.5) - EPS)
                done = done.plus(down.mul(support.time()));
        }
        return done;
    }
}
