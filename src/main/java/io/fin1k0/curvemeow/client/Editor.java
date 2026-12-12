package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import io.fin1k0.curvemeow.diagnostic.Problem;
import io.fin1k0.curvemeow.editor.Draft;
import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Messages;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.*;
import io.fin1k0.curvemeow.sync.*;
import io.fin1k0.curvemeow.templates.*;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.*;

import org.joml.Vector3f;

import java.util.*;

public final class Editor {
    static final Draft draft = new Draft();
    static final Minecraft mc = Minecraft.getInstance();
    static boolean enabled;
    static BlockPos target, hover;
    static Wire.Target original;
    static List<Surgery.Choice> choices = List.of();
    static int selected = -1;
    static UUID pending;
    static net.minecraft.client.multiplayer.ClientLevel editingLevel;
    static Map<BlockPos, Form> old = Map.of();
    static Preview preview;

    record Preview(
            Action action,
            String payload,
            List<Wire.Target> versions,
            Map<BlockPos, Mesh> meshes,
            boolean removal,
            Component label) {}

    static void say(String message) {
        if (mc.player != null)
            mc.player.displayClientMessage(Component.literal("CurveMeow · " + message), true);
    }

    static void attempt(Runnable fn) {
        try {
            fn.run();
        } catch (RuntimeException e) {
            say(Messages.failure(e).getString());
        }
    }

    static void reset() {
        draft.clear();
        target = null;
        original = null;
        old = Map.of();
        cancelPreview();
        draft.cursor = null;
    }

    static void cancelPreview() {
        preview = null;
        choices = List.of();
        selected = -1;
    }

    static void stop() {
        reset();
        enabled = false;
        pending = null;
        editingLevel = null;
    }

    static void tick() {
        if (!enabled) return;
        if (mc.player == null
                || !mc.player.isCreative()
                || editingLevel != null && editingLevel != mc.level) {
            stop();
            return;
        }
        editingLevel = mc.level;
        if (mc.screen != null || preview != null) return;
        hover = null;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = hit.getBlockPos();
            if (Cells.allowed(mc.level.getBlockState(p).getBlock())) hover = p;
            if (draft.locked() || draft.node >= 0 || draft.active != null) return;
            if (hover != null && (target == null || draft.multi() || target.equals(p))) {
                V origin = Cells.v(p),
                        eye = Cells.v(mc.gameRenderer.getMainCamera().getPosition()).minus(origin);
                V point = Cells.v(hit.getLocation()).minus(origin);
                double radius = 16 * point.minus(eye).len() / mc.getWindow().getHeight();
                V snap =
                        Draft.snap(
                                point,
                                eye,
                                draft.grid,
                                WorldQueries.current(mc.level, p).shape().mesh(),
                                draft.project,
                                radius);
                draft.cursor =
                        snap == null
                                ? null
                                : snap.plus(origin).minus(Cells.v(target == null ? p : target));
                return;
            }
        }
        if (!draft.locked() && draft.node < 0 && draft.active == null) draft.cursor = null;
    }

    static BlockPos lock() {
        if (target == null) {
            if (hover == null) throw new Problem("draft.aim");
            target = hover;
            original = Wire.Target.at(mc.level, target);
        }
        return target;
    }

    static Design current() {
        return WorldQueries.current(mc.level, lock());
    }

    static V vec(Vector3f v) {
        return new V(v.x(), v.y(), v.z());
    }

    static void move(int axis, int sign) {
        lock();
        var cam = mc.gameRenderer.getMainCamera();
        draft.move(
                axis,
                sign,
                Draft.directions(
                        vec(cam.getLeftVector()).mul(-1),
                        vec(cam.getUpVector()),
                        vec(cam.getLookVector())));
    }

    static void right() {
        if (preview != null || pending != null) return;
        lock();
        draft.select();
        if (draft.active == null && draft.points.isEmpty())
            say(tr("draft.added", EditorKeys.label(GLFW_KEY_TAB)));
    }

    static void cycle() {
        if (draft.active != null || !draft.points.isEmpty()) throw new Problem("draft.finish");
        if (draft.multi()) {
            split();
            return;
        }
        if (preview != null && choices.isEmpty()) return;
        Form patch = Form.patch(draft.faces);
        if (draft.mode == Draft.Mode.SHEET) {
            apply(new Mpd.Template(new Design(patch, List.of()), false));
            return;
        }
        boolean add = draft.mode == Draft.Mode.ADD;
        if (choices.isEmpty()) choices = Surgery.choices(current().shape(), patch, add);
        selected = (selected + 1) % choices.size();
        var choice = choices.get(selected);
        var step = new Design.Step(add, patch, choice.seed());
        String payload = Mpd.template(new Design(choice.result(), List.of(step)), true);
        preview =
                new Preview(
                        Action.APPLY,
                        payload,
                        List.of(original),
                        Map.of(target, choice.region()),
                        !add,
                        Messages.text(
                                "preview.region",
                                Messages.text(add ? "preview.add" : "preview.cut"),
                                selected + 1,
                                choices.size(),
                                String.format(Locale.ROOT, "%.5f", choice.region().volume())));
    }

    static void apply(Mpd.Template t) {
        Design next = t.apply(current());
        preview =
                new Preview(
                        Action.APPLY,
                        Mpd.template(t.design(), t.recipe()),
                        List.of(original),
                        Map.of(target, next.shape().mesh()),
                        false,
                        t.recipe()
                                ? Messages.text("preview.recipe", t.design().history().size())
                                : Messages.text("preview.shape"));
    }

    static void restore() {
        lock();
        preview =
                new Preview(
                        Action.RESET,
                        "",
                        List.of(original),
                        Map.of(target, Mesh.CUBE),
                        false,
                        Messages.text("preview.reset"));
    }

    static void reopen() {
        var form = current().shape();
        if (form.parts().isEmpty()) throw new Problem("draft.no_face");
        Form.Part part = form.parts().get(0);
        BlockPos at = target;
        if (part.delta() == null) {
            if (form.mesh().solid()) throw new Problem("draft.recipe");
            reset();
            hover = at;
            lock();
            draft.mode = Draft.Mode.SHEET;
            draft.across = false;
            draft.reopen(part.face());
            return;
        }
        if (form.mesh().solid()) throw new Problem("draft.recipe");
        BlockPos anchor = at.subtract(WorldQueries.pos(part.delta()));
        Map<V, Form> group = new LinkedHashMap<>();
        Map<BlockPos, Form> collected = new LinkedHashMap<>();
        for (V delta : Fragments.split(part.face()).keySet()) {
            BlockPos p = anchor.offset(WorldQueries.pos(delta));
            Form f = WorldQueries.current(mc.level, p).shape();
            if (f.parts().isEmpty()) throw new Problem("draft.missing", p.toShortString());
            group.put(delta, f);
            collected.put(p, f);
        }
        Face source = Fragments.join(group);
        reset();
        hover = at;
        lock();
        old = collected;
        draft.mode = Draft.Mode.SHEET;
        draft.across = true;
        draft.reopen(source.map(v -> v.minus(part.delta())));
    }

    static void split() {
        if (draft.faces.size() != 1) throw new Problem("draft.multi");
        Face f = draft.faces.get(0);
        if (f.minDiv() == 1) f = Face.of(f.nodes(), true);
        V anchor = f.nodes().stream().filter(Objects::nonNull).reduce(V::min).orElseThrow().floor();
        var pieces = Fragments.split(f.map(v -> v.minus(anchor)));
        Map<BlockPos, Mesh> drawing = new LinkedHashMap<>();
        Map<BlockPos, Wire.Target> versions = new LinkedHashMap<>();
        Form representative = null;
        boolean surface = draft.mode == Draft.Mode.SHEET;
        boolean add = draft.mode == Draft.Mode.ADD;
        if (!surface) selected = (selected + 1) % (add ? 1 : 2);
        for (var entry : pieces.entrySet()) {
            BlockPos pos = target.offset(WorldQueries.pos(anchor.plus(entry.getKey())));
            if (!Cells.allowed(mc.level.getBlockState(pos).getBlock()))
                throw new Problem("edit.material", pos.toShortString());
            if (pos.equals(target)) representative = entry.getValue();
            if (surface) drawing.put(pos, entry.getValue().mesh());
            else
                drawing.put(
                        pos,
                        BatchCut.choose(
                                        WorldQueries.current(mc.level, pos),
                                        entry.getValue(),
                                        add,
                                        selected == 1)
                                .region());
            versions.put(pos, pos.equals(target) ? original : Wire.Target.at(mc.level, pos));
        }
        if (representative == null) throw new Problem("draft.anchor");
        old.keySet()
                .forEach(
                        p -> {
                            versions.putIfAbsent(p, Wire.Target.at(mc.level, p));
                            drawing.putIfAbsent(p, Mesh.CUBE);
                        });
        versions.remove(target);
        var ordered = new ArrayList<>(versions.values());
        ordered.add(0, original);
        preview =
                new Preview(
                        surface
                                ? (old.isEmpty() ? Action.SPLIT : Action.REBUILD)
                                : add
                                        ? Action.BATCH_ADD
                                        : selected == 1 ? Action.CUT_POSITIVE : Action.CUT_NEGATIVE,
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
                                        selected + 1));
    }

    static void send(boolean back) {
        if (pending != null) return;
        if (!back && preview == null) throw new Problem("draft.select");
        var id = UUID.randomUUID();
        Wire.send(
                new Wire.Request(
                        id,
                        WorldQueries.dim(mc.level),
                        back ? Action.UNDO : preview.action,
                        back ? List.of() : preview.versions,
                        back ? "" : preview.payload));
        pending = id;
    }

    static void reply(Wire.Reply r) {
        if (!r.id().equals(pending)) return;
        pending = null;
        if (r.accepted()) reset();
        else if (target != null && r.status() == Wire.Status.CONFLICT) {
            original = Wire.Target.at(mc.level, target);
            cancelPreview();
        }
    }

    static boolean key(int key, int action, int mods) {
        if (!enabled || mc.screen != null || action == GLFW_RELEASE) return false;
        boolean shift = (mods & GLFW_MOD_SHIFT) != 0;
        if (key == GLFW_KEY_Z && (mods & GLFW_MOD_CONTROL) != 0) {
            attempt(() -> send(true));
            return true;
        }
        Runnable fn =
                switch (key) {
                    case GLFW_KEY_ESCAPE ->
                            () -> {
                                if (draft.locked() || draft.node >= 0) draft.unlock();
                                else if (preview != null) cancelPreview();
                                else if (target != null) reset();
                                else stop();
                            };
                    case GLFW_KEY_ENTER, GLFW_KEY_KP_ENTER -> () -> send(false);
                    case GLFW_KEY_TAB -> Editor::cycle;
                    case GLFW_KEY_BACKSPACE ->
                            () -> {
                                if (preview != null) cancelPreview();
                                else draft.back();
                            };
                    case GLFW_KEY_N -> draft::selectNode;
                    case GLFW_KEY_C -> draft::toggleCurve;
                    case GLFW_KEY_LEFT, GLFW_KEY_RIGHT ->
                            () -> move(0, key == GLFW_KEY_LEFT ? -1 : 1);
                    case GLFW_KEY_UP, GLFW_KEY_DOWN ->
                            () -> move(shift ? 2 : 1, key == GLFW_KEY_DOWN ? -1 : 1);
                    default -> null;
                };
        if (fn == null) return false;
        if (action == GLFW_REPEAT && !(key >= GLFW_KEY_RIGHT && key <= GLFW_KEY_UP)) return true;
        if (preview != null
                && key != GLFW_KEY_TAB
                && key != GLFW_KEY_ENTER
                && key != GLFW_KEY_KP_ENTER
                && key != GLFW_KEY_ESCAPE
                && key != GLFW_KEY_BACKSPACE) return true;
        attempt(fn);
        return true;
    }

    public static boolean intercept(int key, int scan, int action, int mods) {
        return enabled && mc.screen == null && key(EditorKeys.action(key, scan), action, mods);
    }
}
