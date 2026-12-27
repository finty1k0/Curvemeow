package io.finty.curvemeow.server;

import io.finty.curvemeow.forge.SelectionScan;
import io.finty.curvemeow.sync.Wire;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Mpd;

import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Send the occupied cells and custom geometry only. No world chunks are sent to the client. */
final class VolumePages implements SelectionScan.Output {
    private final ServerPlayer player;
    private final Wire.Request request;
    private final List<Wire.Row> rows = new ArrayList<>();
    private int bytes;

    VolumePages(ServerPlayer player, Wire.Request request) {
        this.player = player;
        this.request = request;
    }

    @Override
    public void section(int ordinal, BitSet cubes, Map<Integer, Design> designs) {
        add(new Wire.Row(ordinal, -1, cubes.toByteArray()));
        designs.forEach(
                (i, d) ->
                        add(
                                new Wire.Row(
                                        ordinal,
                                        i,
                                        Mpd.template(d, false).getBytes(StandardCharsets.UTF_8))));
    }

    private void add(Wire.Row row) {
        if (rows.size() >= 512 || bytes + row.data().length > 2 << 20) flush("");
        rows.add(row);
        bytes += row.data().length;
    }

    void flush(String stamp) {
        if (rows.isEmpty() && stamp.isEmpty()) return;
        Wire.send(
                player,
                new Wire.Geometry(request.id(), request.dimension(), List.copyOf(rows), stamp));
        rows.clear();
        bytes = 0;
    }
}
