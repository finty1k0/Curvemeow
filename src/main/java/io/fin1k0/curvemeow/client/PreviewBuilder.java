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
        if (session.volume != null) {
            var options =
                    session.volume.previews(
                            session.mc.level,
                            session.draft.faces,
                            session.draft.mode == Draft.Mode.ADD);
            session.selected = (session.selected + 1) % options.size();
            session.preview = options.get(session.selected);
            return;
        }
        if (session.draft.multi()) {
            var options = split(session.draft.faces, session.draft.mode);
            session.selected = (session.selected + 1) % options.size();
            session.preview = options.get(session.selected);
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
        session.preview = region(patch, add, session.choices, session.selected);
    }

    /** Build both cut proposals once, without accepting the active face or mutating the draft. */
    List<Preview> cuts(List<Face> faces) {
        if (session.volume != null) return session.volume.previews(session.mc.level, faces, false);
        if (session.draft.multi()) return split(faces, Draft.Mode.CUT);
        Form patch = Form.patch(faces);
        var options = Surgery.choices(session.current().shape(), patch, false);
        List<Preview> result = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) result.add(region(patch, false, options, i));
        return List.copyOf(result);
    }

    private Preview region(Form patch, boolean add, List<Surgery.Choice> choices, int selected) {
        var choice = choices.get(selected);
        var step = new Design.Step(add, patch, choice.seed());
        String payload = Mpd.template(new Design(choice.result(), List.of(step)), true);
        return new Preview(
                Action.APPLY,
                payload,
                List.of(session.original),
                Map.of(session.target, choice.region()),
                !add,
                Messages.text(
                        "preview.region",
                        Messages.text(add ? "preview.add" : "preview.cut"),
                        selected + 1,
                        choices.size(),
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

    private List<Preview> split(List<Face> faces, Draft.Mode mode) {
        if (faces.size() != 1) throw new Problem("draft.multi");
        Face f = faces.get(0);
        if (f.minDiv() == 1) f = Face.of(f.nodes(), true);
        V anchor = f.nodes().stream().filter(Objects::nonNull).reduce(V::min).orElseThrow().floor();
        var pieces = Fragments.split(f.map(v -> v.minus(anchor)));
        boolean surface = mode == Draft.Mode.SHEET, add = mode == Draft.Mode.ADD;
        Map<BlockPos, Mesh> first = new LinkedHashMap<>(), second = new LinkedHashMap<>();
        Map<BlockPos, Wire.Target> versions = new LinkedHashMap<>();
        Form representative = null;
        for (var entry : pieces.entrySet()) {
            BlockPos pos = session.target.offset(WorldQueries.pos(anchor.plus(entry.getKey())));
            if (!Cells.allowed(session.mc.level.getBlockState(pos).getBlock()))
                throw new Problem("edit.material", pos.toShortString());
            if (pos.equals(session.target)) representative = entry.getValue();
            if (surface) first.put(pos, entry.getValue().mesh());
            else {
                var current = WorldQueries.current(session.mc.level, pos);
                var choices = Surgery.choices(current.shape(), entry.getValue(), add);
                if (add) first.put(pos, choices.get(0).region());
                else {
                    // The order returned by Surgery can differ between adjacent cells.
                    for (var choice : choices)
                        (choice.positive() ? second : first).put(pos, choice.region());
                    if (!first.containsKey(pos) || !second.containsKey(pos))
                        throw new Problem("template.direction");
                }
            }
            versions.put(
                    pos,
                    pos.equals(session.target)
                            ? session.original
                            : Wire.Target.at(session.mc.level, pos));
        }
        if (representative == null) throw new Problem("draft.anchor");
        if (surface)
            session.old
                    .keySet()
                    .forEach(
                            p -> {
                                versions.putIfAbsent(p, Wire.Target.at(session.mc.level, p));
                                first.putIfAbsent(p, Mesh.CUBE);
                            });
        versions.remove(session.target);
        var ordered = new ArrayList<>(versions.values());
        ordered.add(0, session.original);
        String payload = Mpd.template(new Design(representative, List.of()), false);
        if (surface)
            return List.of(
                    new Preview(
                            session.old.isEmpty() ? Action.SPLIT : Action.REBUILD,
                            payload,
                            ordered,
                            first,
                            false,
                            Messages.text("preview.multi", first.size())));
        if (add) return List.of(batch(Action.BATCH_ADD, payload, ordered, first, 1));
        return List.of(
                batch(Action.CUT_NEGATIVE, payload, ordered, first, 1),
                batch(Action.CUT_POSITIVE, payload, ordered, second, 2));
    }

    private Preview batch(
            Action action,
            String payload,
            List<Wire.Target> versions,
            Map<BlockPos, Mesh> drawing,
            int side) {
        boolean cut = action != Action.BATCH_ADD;
        return new Preview(
                action,
                payload,
                versions,
                drawing,
                cut,
                Messages.text(
                        "preview.batch",
                        Messages.text(cut ? "preview.cut" : "preview.add"),
                        drawing.size(),
                        side));
    }
}
