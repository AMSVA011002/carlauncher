import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import lk.vezel.console.nav.LankaCompiler;
import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter;
import lk.vezel.console.nav.LankaRouter.Route;

/** No Android, network, emulator, or external map data is required by CI. */
public final class NavigationTest {
    private static void check(boolean pass, String test) { if (!pass) throw new AssertionError(test); }
    private static Point p(double lat, double lon) { return Point.of(lat, lon); }
    private static void noRoute(LankaMap map, Point a, Point b, String explanation) throws IOException {
        try { LankaRouter.route(map, a, b); throw new AssertionError(explanation); }
        catch (LankaRouter.NoRoute expected) { /* not routable */ }
    }
    private static void rejected(File dir, String name) throws IOException {
        try {
            LankaCompiler.compile(new File(dir, name), dir, new File(dir, "rejected.vlk"), (s, n, t) -> {});
            throw new AssertionError("Imported " + name);
        } catch (IOException expected) { check(expected.getMessage().contains("Invalid Sri Lanka map"), "bad PBF message"); }
    }
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File pbf = new File(dir, "sri-lanka.osm.pbf"), pack = new File(dir, "map.vlk");
        LankaCompiler.compile(pbf, dir, pack, (s, n, t) -> {});
        LankaMap map = LankaMap.open(pack);
        check(map.timestamp == 1_798_900_000L, "header snapshot date");
        check(map.search("වැව", null).get(0).title.equals("Lake Junction"), "Sinhala alias");
        check(map.search("குளம்", null).size() == 1, "Tamil alias");
        check(map.search("Sparse Village", null).size() == 1, "non-dense node");
        check(map.search("Test Hospital", null).get(0).kind().equals("Place"), "POI");
        check(map.search("6.9001, 79.9002", null).size() == 1 && map.search("51.5,-0.1", null).isEmpty(), "local coordinates only");
        check(!p(9.4, 79.25).covered() && map.search("Overseas", null).isEmpty() && map.search("Not Sri Lanka", null).isEmpty(), "Sri Lanka clip excludes nearby foreign data");
        check(map.search("Private Cut", null).isEmpty() && map.search("Walk Only", null).isEmpty(), "private and foot-only ways not imported");

        Set<Integer> edges = new HashSet<>();
        map.viewport(LankaRegion.SOUTH, LankaRegion.WEST, LankaRegion.NORTH, LankaRegion.EAST, 6, e -> {
            check(edges.add(e), "duplicate spatial cell entry");
            for (int i = 0; i < map.shapeCount(e); i++) check(new Point(map.lat(e, i), map.lon(e, i)).covered(), "every shape is in the country");
        });
        check(edges.size() == map.edgeCount(), "spatial index covers every road");
        Point start = p(6.9000, 79.901), end = p(6.9099, 79.910);
        Route route = LankaRouter.route(map, start, end);
        check(route.meters > 4200 && route.meters < 4700, "turn restriction sends traffic around block");
        check(route.steps.size() >= 3 && route.steps.stream().anyMatch(s -> s.instruction.contains("Park Road")), "turn guidance from road names");
        check(LankaRegion.meters(route.point(0), start) < 3 && LankaRegion.meters(route.end(), end) < 3, "sub-edge snap/geometry");
        LankaRouter.Match live = route.match(route.point(1), 0, 1_500);
        check(live.gap < 1 && live.along > 500, "follow the matched route segment");
        check(route.match(p(6.93, 79.91), 0, 1_500).gap > 70, "off-route detection");

        Point oneStart = p(7.0504, 80.1012), oneEnd = p(7.0502, 80.1086);
        Route one = LankaRouter.route(map, oneStart, oneEnd);
        check(one.size() == 3 && one.meters > LankaRegion.meters(oneStart, oneEnd), "preserve the bend in a partially traversed edge");
        noRoute(map, oneEnd, oneStart, "must not reverse a one-way");
        check(LankaRouter.route(map, p(7.1, 80.209), p(7.1, 80.201)).meters > 800, "oneway=-1 succeeds only in reverse");
        noRoute(map, p(7.1, 80.201), p(7.1, 80.209), "oneway=-1 disallows forward");
        noRoute(map, p(7.15, 80.3005), p(7.15, 80.307), "barrier must disconnect its road");
        noRoute(map, p(51.5, -.1), end, "out-of-country route rejected");
        noRoute(map, p(7.9, 81), end, "do not invent a straight-line route across missing data");

        rejected(dir, "truncated.osm.pbf");
        rejected(dir, "world.osm.pbf");
        try {
            LankaCompiler.compile(pbf, dir, new File(dir,"cancelled.vlk"), (s,n,t) -> { throw new InterruptedIOException(); });
            throw new AssertionError("cancelled import was not interrupted");
        } catch (InterruptedIOException expected) { /* previous map remains readable */ }
        check(Files.notExists(new File(dir, "cancelled.vlk").toPath()) && LankaMap.open(pack).edgeCount() == edges.size(), "cancel preserves installed pack");
        System.out.println("Sri Lanka OSM PBF, country boundary, offline search, route restrictions, snapping, GPS matching and cancellation tests passed.");
    }
}
