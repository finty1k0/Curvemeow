package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import java.util.*;

final class PreviewBuilder {
    private final EditSession session;

    PreviewBuilder(EditSession session) {
        this.session = session;
    }

    void cycle() {
        if (session.draft.active() != null || !session.draft.points().isEmpty())
            throw new Problem("draft.finish");
        session.cycle(regions(session.draft.faces(), session.draft.adding()));
    }

    /** Hover never commits or mutates the draft. */
    List<Preview> regions(List<Face> faces, boolean add) {
        if (session.volume() != null)
            return session.volume().previews(session.mc.level, faces, add);
        Form patch = Form.patch(faces);
        var options = Surgery.choices(session.current().shape(), patch, add);
        List<Preview> result = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) result.add(region(patch, add, options, i));
        return List.copyOf(result);
    }

    private Preview region(Form patch, boolean add, List<Surgery.Choice> choices, int selected) {
        var choice = choices.get(selected);
        var step = new Design.Step(add, patch, choice.seed());
        String payload = Mpd.template(new Design(choice.result(), List.of(step)), true);
        return new Preview(
                Action.APPLY,
                payload,
                List.of(session.original()),
                Map.of(session.target(), choice.region()),
                !add,
                Messages.text(
                        "preview.region",
                        Messages.text(add ? "preview.add" : "preview.cut"),
                        selected + 1,
                        choices.size(),
                        String.format(Locale.ROOT, "%.5f", choice.region().volume())));
    }
}
