package verify;

import static io.finty.curvemeow.forge.PathSelection.Profile.*;

import io.finty.curvemeow.forge.*;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.render.PathLines;
import io.finty.curvemeow.sync.*;

import net.minecraft.core.BlockPos;

import java.util.*;

final class PathChecks {
    static void run() {
        for (int x : new int[] {0, -29000000}) {
            var a = new BlockPos(x, 60, x);
            var center = PathLines.center(a);
            assert center.equals(new V(x + .5, 60.5, x + .5));
            var lines = new ArrayList<V>();
            PathLines.segment(center, center, tube(1), (u, v) -> lines.add(u));
            assert lines.isEmpty();
            PathLines.segment(center, center.plus(V.Z), column(3, 1, 2, 1), (u, v) -> lines.add(u));
            assert lines.size() == 12;
            lines.clear();
            PathLines.segment(center, center.plus(V.Y), tube(1), (u, v) -> lines.add(u));
            assert lines.size() == 28;
            var path =
                    new PathSelection(
                            List.of(a, a.south(10), a.south(10).above(6).east(8)),
                            column(3, 1, 2, 1));
            assert path.length() == 20 && path.segments().get(1).start() == 10;
            assert path.contains(a.south(4).east(3).above(2));
            assert !path.contains(a.south(4).west(2));
            assert path.contains(a.south(10).east(4).above(3));
            assert !path.contains(a.south(4).below(2));
            assert PathCodec.decode(PathCodec.encode(path)).equals(path);
            var pipe = new PathSelection(List.of(a, a.above(10), a), tube(1.5));
            assert pipe.contains(a.above(7).east().north()) && !pipe.contains(a.above(5).west(2));
            assert pipe.contains(a.below()) && !pipe.contains(a.below(2));
            var line = new PathSelection(List.of(a, a.offset(2, 20, 1)), tube(0));
            for (int i = 0; i <= 20; i++)
                assert line.contains(a.offset(Math.round(i * .1f), i, Math.round(i * .05f)));
            try {
                new PathSelection(List.of(a, a), tube(0));
                throw new AssertionError();
            } catch (IllegalArgumentException ok) {
            }
            for (var test :
                    List.of(
                            path,
                            pipe,
                            line,
                            new PathSelection(
                                    List.of(
                                            a.west(17),
                                            a.east(18).north(5),
                                            a.north(12),
                                            a.west(17)),
                                    column(1, 4, 3, 2)))) {
                var selection = Selection.path(test);
                var members = new HashSet<>(selection.positions());
                assert members.size() == selection.sections().volume();
                for (var p : BlockPos.betweenClosed(a.offset(-24, -5, -20), a.offset(25, 24, 20))) {
                    assert selection.contains(p) == test.contains(p) : p;
                    assert selection.contains(p) == members.contains(p);
                }
                for (int i = 0; i < selection.sections().count(); i++) {
                    var part = selection.sections().columnPart(i);
                    var p = part.first();
                    assert selection.contains(p)
                            && selection
                                    .sections()
                                    .part(
                                            selection
                                                    .sections()
                                                    .ordinal(p.getX(), p.getY(), p.getZ()))
                                    .equals(part);
                }
            }
            var huge =
                    Selection.path(
                            new PathSelection(
                                    List.of(a, a.offset(3000, 3, 3000)), column(5, 5, 6, 2)));
            assert huge.sections().volume() < 500000 && huge.sections().count() < 2000;
            assert !huge.contains(a.east(2000));
            System.out.println(
                    "RENDER CHECK sparse path count="
                            + huge.sections().count()
                            + " blocks="
                            + huge.sections().volume());
            System.out.println("RENDER CHECK path geometry pass " + x);
        }
    }
}
