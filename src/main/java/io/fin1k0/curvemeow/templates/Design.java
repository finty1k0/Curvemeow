package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.geometry.*;

import java.util.*;

public record Design(Form shape, List<Step> history) {
    public static final Design CUBE = new Design(new Form(Mesh.CUBE), List.of());

    public record Step(boolean add, Form patch, V seed) {}

    public Design {
        history = List.copyOf(history);
        if (history.size() > 128) throw new IllegalArgumentException("历史已达 128 步，请保存或清空");
    }

    public Design replay(List<Step> steps) {
        Form next = shape;
        int i = 0;
        for (Step step : steps) {
            i++;
            try {
                next =
                        Surgery.choices(next, step.patch, step.add).stream()
                                .filter(c -> Surgery.inside(c.region(), step.seed))
                                .findFirst()
                                .orElseThrow(() -> new IllegalArgumentException("参考点失效"))
                                .result();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("第 " + i + " 步 " + e.getMessage(), e);
            }
        }
        var combined = new ArrayList<>(history);
        combined.addAll(steps);
        return new Design(next, combined);
    }
}
