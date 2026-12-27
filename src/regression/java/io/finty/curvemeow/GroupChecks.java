package io.finty.curvemeow;

import static io.finty.curvemeow.PrototypeChecks.*;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.storage.*;
import io.finty.curvemeow.templates.*;
import io.finty.curvemeow.templates.Mpd.*;

import java.nio.file.*;
import java.util.*;

final class GroupChecks {
    static void run() throws Exception {
        var path =
                Files.createTempDirectory(
                        Files.createDirectories(Path.of("build/regression")), "groups-");
        String dim = "minecraft:overworld";
        Region left = Region.at(dim, -1, 0), right = Region.at(dim, 0, 0);
        var group = new Group(UUID.randomUUID(), 2);
        var plain = new Entry("minecraft:stone", 4, Design.CUBE, group);
        var ramp =
                new Entry("minecraft:stone", 5, new Design(new Form(Mesh.RAMP), List.of()), group);
        var a = V.X.mul(-1);
        var b = V.ZERO;
        String text = Mpd.region(left, Map.of(a, plain));
        ok(text.contains("VERSION 4") && text.contains("MEMBER ") && !text.contains("SHAPE"));
        BodyChecks.reject(() -> Mpd.readRegion(left, text.replace("VERSION 4", "VERSION 3")));
        try (var store = new RegionStore(path)) {
            store.change(left, a, plain);
            BodyChecks.reject(() -> store.members(dim, group.id()));
            store.change(right, b, ramp);
            ok(store.members(dim, group.id()).equals(Map.of(a, plain, b, ramp)));
        }
        try (var store = new RegionStore(path)) {
            ok(store.members(dim, group.id()).equals(Map.of(a, plain, b, ramp)));
            store.change(left, a, null);
            BodyChecks.reject(() -> store.members(dim, group.id()));
            store.change(right, b, new Entry(ramp.block(), 6, ramp.design()));
            ok(store.members(dim, group.id()).isEmpty());
        }
        try (var store = new RegionStore(path)) {
            ok(store.members(dim, group.id()).isEmpty());
            ok(store.region(right).get(b).design().equals(ramp.design()));
        }
    }
}
