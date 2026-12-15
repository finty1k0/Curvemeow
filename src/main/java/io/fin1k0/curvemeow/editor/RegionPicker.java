package io.fin1k0.curvemeow.editor;

import io.fin1k0.curvemeow.geometry.*;

import java.util.List;

/** Compare all candidate boundaries on the same finite ray, including across different cells. */
public final class RegionPicker {
    public record Part(int side, V origin, Mesh mesh) {}

    public static int nearest(List<Part> parts, V eye, V ray) {
        double best = Double.POSITIVE_INFINITY;
        int side = -1;
        for (Part part : parts) {
            V local = eye.minus(part.origin);
            if (!crossesCell(local, ray)) continue;
            for (Tri t : part.mesh.triangles()) {
                double hit = t.ray(local, ray);
                if (hit < best - 1e-10) {
                    best = hit;
                    side = part.side;
                }
            }
        }
        return side;
    }

    private static boolean crossesCell(V eye, V ray) {
        double near = 0, far = 1;
        for (int axis = 0; axis < 3; axis++) {
            double d = ray.get(axis), p = eye.get(axis);
            if (d == 0) {
                if (p < 0 || p > 1) return false;
                continue;
            }
            double a = -p / d, b = (1 - p) / d;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
            if (near > far) return false;
        }
        return true;
    }
}
