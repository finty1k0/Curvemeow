package io.fin1k0.curvemeow.templates;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.geometry.*;

/** Select the same oriented side of the source patch independently in each affected cell. */
public final class BatchCut {
    public static Surgery.Choice choose(Design before, Form patch, boolean add, boolean positive) {
        return Surgery.choices(before.shape(), patch, add).stream()
                .filter(choice -> add || choice.positive() == positive)
                .findFirst()
                .orElseThrow(() -> new Problem("template.direction"));
    }
}
