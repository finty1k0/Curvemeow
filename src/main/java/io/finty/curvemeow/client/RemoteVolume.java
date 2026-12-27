package io.finty.curvemeow.client;

import io.finty.curvemeow.diagnostic.Problem;
import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.modeling.Assembly;
import io.finty.curvemeow.sync.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

import java.util.*;

/** A private input to the preview solver. Never insert remote blocks into the client level. */
final class RemoteVolume {
    private final UUID id = UUID.randomUUID();
    private final String dimension;
    private final Selection box;
    private final List<BitSet> cubes = new ArrayList<>();
    private final Map<V, Design> models = new HashMap<>();
    private boolean full = true;
    private long lastPacket;
    private String stamp;
    private RuntimeException failure;

    RemoteVolume(Level level, Selection box, List<CellVersion> corners) {
        this.box = box;
        dimension = WorldQueries.dim(level);
        lastPacket = level.getGameTime();
        Wire.send(
                new Wire.Request(
                        id,
                        dimension,
                        Action.SCAN_VOLUME,
                        corners,
                        PathCodec.wrap(box.path(), "")));
    }

    boolean matches(UUID request, String dim) {
        return pending() && id.equals(request) && dimension.equals(dim);
    }

    void cancel() {
        var mc = Minecraft.getInstance();
        if (pending()
                && mc.getConnection() != null
                && mc.level != null
                && WorldQueries.dim(mc.level).equals(dimension))
            Wire.send(new Wire.Request(id, dimension, Action.CANCEL_VOLUME, List.of(), ""));
    }

    void tick(Level level) {
        if (pending() && level.getGameTime() - lastPacket > 1400) {
            cancel();
            failure = new Problem("edit.scan_timeout");
        }
    }

    void reply(Level level, Wire.Reply reply) {
        lastPacket = level.getGameTime();
        if (reply.status() != Wire.Status.PROGRESS) {
            failure = new Problem("edit.scan_failed", reply.message().getString());
        }
    }

    void accept(Level level, Wire.Geometry page, Iterator<Design> decoded) {
        lastPacket = level.getGameTime();
        var directory = box.sections();
        try {
            for (var row : page.rows()) {
                var part = directory.columnPart(row.section());
                if (row.cell() < 0) {
                    var mask = BitSet.valueOf(row.data());
                    if (row.section() != count() || mask.length() > part.size())
                        throw new Problem("edit.message");
                    if (box.path() != null)
                        for (int k = mask.nextSetBit(0); k >= 0; k = mask.nextSetBit(k + 1))
                            if (!box.contains(part.at(k))) throw new Problem("edit.outside_volume");
                    cubes.add(mask);
                    full &= mask.cardinality() == part.size();
                } else {
                    if (row.section() != count() - 1
                            || row.cell() >= part.size()
                            || cubes.get(row.section()).get(row.cell()))
                        throw new Problem("edit.message");
                    if (!box.contains(part.at(row.cell())))
                        throw new Problem("edit.outside_volume");
                    var at = Coordinates.v(part.at(row.cell()).subtract(box.min()));
                    var d = decoded.next();
                    if (models.putIfAbsent(at, d) != null) throw new Problem("edit.message");
                }
            }
            if (!page.stamp().isEmpty()) {
                if (count() != directory.count() || !page.stamp().startsWith("r"))
                    throw new Problem("edit.message");
                stamp = page.stamp();
            }
        } catch (RuntimeException e) {
            cancel();
            failure = e;
        }
    }

    int count() {
        return cubes.size();
    }

    boolean pending() {
        return failure == null && stamp == null;
    }

    String stamp() {
        if (failure != null) throw failure;
        if (pending()) throw new Problem("hud.wait");
        return stamp;
    }

    Design design(V at) {
        stamp();
        return models.getOrDefault(at, Design.CUBE);
    }

    Map<V, Form> forms() {
        var forms = new LinkedHashMap<V, Form>();
        visitCubes(pos -> forms.put(pos, Design.CUBE.shape()));
        models.forEach((pos, d) -> forms.put(pos, d.shape()));
        return forms;
    }

    private void visitCubes(java.util.function.Consumer<V> consume) {
        stamp();
        var directory = box.sections();
        for (int i = 0; i < cubes.size(); i++) {
            var mask = cubes.get(i);
            var part = directory.columnPart(i);
            for (int k = mask.nextSetBit(0); k >= 0; k = mask.nextSetBit(k + 1))
                consume.accept(Coordinates.v(part.at(k).subtract(box.min())));
        }
    }

    Body body() {
        stamp();
        if (box.path() == null && full) return Body.box(V.ZERO, box.size());
        var cells = new TreeMap<V, Mesh>();
        visitCubes(pos -> cells.put(pos, Mesh.CUBE));
        models.forEach((pos, d) -> cells.put(pos, d.shape().mesh()));
        return Assembly.join(box.size(), cells);
    }
}
