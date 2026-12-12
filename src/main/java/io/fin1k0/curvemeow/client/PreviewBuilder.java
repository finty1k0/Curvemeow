package io.fin1k0.curvemeow.client;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.core.BlockPos;

import java.util.*;

final class PreviewBuilder {
    private final EditSession session;

    PreviewBuilder(EditSession session) {
        this.session = session;
    }

    void cycle() {
        if (session.draft.active != null || !session.draft.points.isEmpty())
            throw new Problem("draft.finish");
        if (session.draft.multi()) {
            split();
            return;
        }
        if (session.preview != null && session.choices.isEmpty()) return;
        Form patch = Form.patch(session.draft.faces);
        if (session.draft.mode == Draft.Mode.SHEET) {
            apply(new Mpd.Template(new Design(patch, List.of()), false));
            return;
        }
        boolean add = session.draft.mode == Draft.Mode.ADD;
        if (session.choices.isEmpty())
            session.choices = Surgery.choices(session.current().shape(), patch, add);
        session.selected = (session.selected + 1) % session.choices.size();
        var choice = session.choices.get(session.selected);
        var step = new Design.Step(add, patch, choice.seed());
        String payload = Mpd.template(new Design(choice.result(), List.of(step)), true);
        session.preview =
                new Preview(
                        Action.APPLY,
                        payload,
                        List.of(session.original),
                        Map.of(session.target, choice.region()),
                        !add,
                        Messages.text(
                                "preview.region",
                                Messages.text(add ? "preview.add" : "preview.cut"),
                                session.selected + 1,
                                session.choices.size(),
                                String.format(Locale.ROOT, "%.5f", choice.region().volume())));
    }

    void apply(Mpd.Template t) {
        Design next = t.apply(session.current());
        session.preview =
                new Preview(
                        Action.APPLY,
                        Mpd.template(t.design(), t.recipe()),
                        List.of(session.original),
                        Map.of(session.target, next.shape().mesh()),
                        false,
                        t.recipe()
                                ? Messages.text("preview.recipe", t.design().history().size())
                                : Messages.text("preview.shape"));
    }

    void restore() {
        session.lock();
        session.preview =
                new Preview(
                        Action.RESET,
                        "",
                        List.of(session.original),
                        Map.of(session.target, Mesh.CUBE),
                        false,
                        Messages.text("preview.reset"));
    }

    private void split() {
        if (session.draft.faces.size() != 1) throw new Problem("draft.multi");
        Face f = session.draft.faces.get(0);
        if (f.minDiv() == 1) f = Face.of(f.nodes(), true);
        V anchor = f.nodes().stream().filter(Objects::nonNull).reduce(V::min).orElseThrow().floor();
        var pieces = Fragments.split(f.map(v -> v.minus(anchor)));
        Map<BlockPos, Mesh> drawing = new LinkedHashMap<>();
        Map<BlockPos, Wire.Target> versions = new LinkedHashMap<>();
        Form representative = null;
        boolean surface = session.draft.mode == Draft.Mode.SHEET;
        boolean add = session.draft.mode == Draft.Mode.ADD;
        if (!surface) session.selected = (session.selected + 1) % (add ? 1 : 2);
        for (var entry : pieces.entrySet()) {
            BlockPos pos = session.target.offset(WorldQueries.pos(anchor.plus(entry.getKey())));
            if (!Cells.allowed(session.mc.level.getBlockState(pos).getBlock()))
                throw new Problem("edit.material", pos.toShortString());
            if (pos.equals(session.target)) representative = entry.getValue();
            if (surface) drawing.put(pos, entry.getValue().mesh());
            else
                drawing.put(
                        pos,
                        BatchCut.choose(
                                        WorldQueries.current(session.mc.level, pos),
                                        entry.getValue(),
                                        add,
                                        session.selected == 1)
                                .region());
            versions.put(
                    pos,
                    pos.equals(session.target)
                            ? session.original
                            : Wire.Target.at(session.mc.level, pos));
        }
        if (representative == null) throw new Problem("draft.anchor");
        session.old
                .keySet()
                .forEach(
                        p -> {
                            versions.putIfAbsent(p, Wire.Target.at(session.mc.level, p));
                            drawing.putIfAbsent(p, Mesh.CUBE);
                        });
        versions.remove(session.target);
        var ordered = new ArrayList<>(versions.values());
        ordered.add(0, session.original);
        session.preview =
                new Preview(
                        surface
                                ? (session.old.isEmpty() ? Action.SPLIT : Action.REBUILD)
                                : add
                                        ? Action.BATCH_ADD
                                        : session.selected == 1
                                                ? Action.CUT_POSITIVE
                                                : Action.CUT_NEGATIVE,
                        Mpd.template(new Design(representative, List.of()), false),
                        ordered,
                        drawing,
                        !surface && !add,
                        surface
                                ? Messages.text("preview.multi", drawing.size())
                                : Messages.text(
                                        "preview.batch",
                                        Messages.text(add ? "preview.add" : "preview.cut"),
                                        drawing.size(),
                                        session.selected + 1));
    }
}
