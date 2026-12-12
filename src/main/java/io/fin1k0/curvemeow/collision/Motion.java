package io.fin1k0.curvemeow.collision;

import static io.fin1k0.curvemeow.collision.Hull.*;

import io.fin1k0.curvemeow.geometry.V;

import java.util.List;

public record Motion(List<Obstacle> meshes, List<Box> boxes) {
    public record Obstacle(V origin, Hull hull) {}

    private Hit sweep(Box b, V d) {
        Hit first = null;
        for (Obstacle o : meshes) first = earlier(first, o.hull.sweep(b.move(o.origin.mul(-1)), d));
        for (Box target : boxes) first = earlier(first, Hull.againstBox(b, d, target));
        return first;
    }

    public boolean canStep(Box b, V wanted) {
        for (Obstacle o : meshes) {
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
