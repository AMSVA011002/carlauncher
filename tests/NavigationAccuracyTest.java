import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import lk.vezel.console.nav.LankaGuidance;
import lk.vezel.console.nav.LankaGuidance.Fix;
import lk.vezel.console.nav.LankaGuidance.State;
import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaMap.Place;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter;
import lk.vezel.console.nav.LankaRouter.Route;
import lk.vezel.console.nav.LankaRouter.Step;

/** Deterministic route replay: do not imply that simulated fixes are head-unit measurements. */
public final class NavigationAccuracyTest {
    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }
    private static Point p(double lat, double lon) { return Point.of(lat, lon); }
    private static Fix fix(Point p, long time, float accuracy, float speed, float heading) { return new Fix(p, time, accuracy, speed, heading, 15); }
    private static Route live(LankaMap map, Fix fix, Point destination) throws IOException { return LankaRouter.routeFromGps(map, fix, Place.pin(destination), fix.time); }
    private static void update(LankaGuidance guide, Point p, long time, float accuracy, float speed, float heading) {
        guide.update(fix(p, time, accuracy, speed, heading), time + 100);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File pack = new File(dir, "map.vlk");
        LankaMap map = LankaMap.open(pack);
        search(map);
        positionAndReroute(map);
        shortestCarRoute(map);
        maneuvers(map);
        compatibility(dir, pack);
        System.out.println("Expanded multilingual search, legacy packs, bearing-aware snap, GPS replay, shortest car routes, expressway access and maneuver tests passed.");
    }

    private static void search(LankaMap map) {
        check(map.enhancedIndex, "new pack schema");
        check(map.search("වැව පාර", null).get(0).title.equals("Lake Road"), "Sinhala road name");
        check(map.search("ஏரி சாலை", null).get(0).title.equals("Lake Road"), "Tamil road name");
        check(map.search("b123", null).get(0).title.equals("Lake Road"), "numbered road ref");
        Place school = map.search("වැව විදුහල", null).get(0);
        check(school.title.equals("Closed School") && school.locality.contains("Moor Quarter"), "closed way school with locality");
        check(LankaRegion.meters(school.point, p(6.90055, 79.9083)) < 1, "area pin represents footprint rather than an arbitrary road");
        check(map.search("ஏரி பள்ளி", null).get(0).title.equals(school.title), "Tamil area name");
        check(map.search("junior classes", null).get(0).title.equals(school.title), "alternate names split at semicolons");
        check(map.search("junior school", null).isEmpty(), "don't mix tokens from unrelated aliases");
        check(map.search("closed school", school.point).size() == 1, "duplicate adjacent node and area suppressed");
        check(map.search("school closed", null).size() == 1 && map.search("closed sch", null).size() == 1, "reordered words and final-word prefix");
        check(map.search("outside polygon", null).isEmpty() && map.search("open way school", null).isEmpty(), "reject incomplete/outside area places");
        check(map.search("Polygon Car Park", null).size() == 1, "parking POI geometry independent of the road graph");
        check(map.search("8/3 Park Road", null).get(0).kind().equals("Address"), "way address lookup");
        Place address = map.search("42/1 Lake Road, Lake Junction", null).get(0);
        check(address.title.equals("42/1 Lake Road") && address.locality.contains("10300"), "address with locality and postcode");
        check(map.search("lake road 42/1 10300", null).get(0).title.equals(address.title), "address tokens and postcode");
        List<Place> number42 = map.search("42 Lake Road", null);
        check(number42.size() == 1 && number42.get(0).title.equals("42 Lake Road"), "42 does not match 42/1");
        check(map.search("4 Lake Road", null).isEmpty() && map.search("421 Lake Road", null).isEmpty(), "no invented or truncated house numbers");
        List<Place> local = map.search("test hospital", p(7.3, 80.45));
        check(local.size() == 2 && local.get(0).locality.equals("Hill Town"), "nearby exact duplicate wins");
        List<Place> qualified = map.search("hospital, Lake Junction", p(7.3, 80.45));
        check(qualified.size() == 1 && qualified.get(0).locality.equals("Lake Junction"), "comma locality restricts duplicate hits");
        check(map.search("Lake Road, Lake Junction", null).get(0).title.equals("Lake Road"), "locality inferred from nearby mapped settlement when untagged");
        check(map.search("Harbour", null).size() == 1 && map.search("Harbour", null).get(0).title.equals("Harbour Inn"), "ramp sign isn't a false POI");
    }

    private static void positionAndReroute(LankaMap map) throws IOException {
        Point origin = p(7.32009, 80.301), finish = p(7.32, 80.3045);
        Route forward = live(map, fix(origin, 1000, 6, 15, 90), finish);
        Route parked = live(map, fix(origin, 1000, 6, 0, 90), finish);
        Fix noisyHeading = new Fix(origin, 1000, 6, 15, 90, 65);
        Route uncertain = live(map, noisyHeading, finish);
        check(forward.point(0).lat == 7_320_000 && forward.meters < 400, "nearer opposing carriageway rejected when moving east");
        check(parked.point(0).lat == 7_320_110 && parked.meters > forward.meters + 160, "ignore bearing at a standstill");
        check(uncertain.point(0).lat == parked.point(0).lat, "ignore poor bearing accuracy");
        check(live(map, fix(p(7.32011, 80.305), 1000, 5, 15, 270), p(7.32011, 80.301)).point(0).lat == 7_320_110, "heading respects a reverse-tagged one-way");
        Fix wrongWay = fix(p(7.05, 80.107), 1000, 4, 18, 268);
        try { live(map, wrongWay, p(7.0501, 80.108)); throw new AssertionError("do not start against a one-way"); }
        catch (LankaRouter.NoRoute expected) { check(expected.getMessage().contains("direction"), "explain unmatched heading"); }
        Fix weak = fix(origin, 1000, 52, 15, 90);
        try { live(map, weak, finish); throw new AssertionError("don't route from a weak fix"); }
        catch (LankaRouter.NoRoute expected) { /* wait for a better fix */ }
        try {
            LankaRouter.routeFromGps(map, fix(origin, 1000, 5, 15, 90), Place.pin(finish), 8200);
            throw new AssertionError("don't plan from stale GPS");
        } catch (LankaRouter.NoRoute expected) { /* wait for fresh GPS */ }
        Route throughRule = live(map, fix(p(6.9, 79.91), 1000, 6, 10, 90), p(6.9099, 79.91));
        check(throughRule.meters > 3000, "known incoming road still obeys no-left rule at exact junction");

        LankaGuidance guide = new LankaGuidance(map, forward, 1000);
        guide.update(fix(origin, 1000, 6, 15, 90), 1000);
        check(guide.state() == State.ON_ROUTE && guide.matchedPoint() != null && guide.matchedPoint().lat == 7_320_000, "snap only a credible display position");
        update(guide, p(7.32, 80.30116), 2000, 5, 15, 90);
        float progress = guide.traveled();
        check(progress > 15 && progress < 20, "track real advance along the route");
        update(guide, p(7.32, 80.30120), 3000, 5, 0, 90);
        check(guide.traveled() == progress, "stop GPS jitter moving the next-turn prompt");
        update(guide, p(7.320155, 80.30215), 4000, 46, 15, 90);
        check(guide.state() == State.WAITING && guide.matchedPoint() == null && guide.traveled() == progress, "bad fix pauses, not reroute or advance");
        guide.update(fix(p(7.32, 80.30132), 5000, 5, 15, 90), 10_000);
        check(guide.state() == State.WAITING, "stale fix remains paused");
        update(guide, p(7.32, 80.30215), 11_000, 5, 15, 90);
        check(guide.state() == State.ON_ROUTE && guide.traveled() > 120, "resume on a fresh, plausible fix");
        progress = guide.traveled();
        // The same-direction frontage road is only 17 m away, within a normal route corridor.
        update(guide, p(7.320155, 80.30229), 12_000, 5, 15, 90);
        check(guide.state() == State.CHECKING && guide.traveled() == progress, "prefer clearly better-supported parallel road");
        for (int i = 0; i < 4; i++) update(guide, p(7.320155, 80.30229), 12_000, 5, 15, 90);
        check(guide.state() == State.CHECKING, "one repeated GPS timestamp is not reroute evidence");
        update(guide, p(7.320155, 80.30242), 13_000, 5, 15, 90);
        update(guide, p(7.320155, 80.30255), 14_000, 40, 15, 90);
        update(guide, p(7.320155, 80.30266), 15_000, 5, 15, 90);
        check(guide.state() == State.CHECKING, "weak fixes clear consecutive off-route evidence");
        update(guide, p(7.320155, 80.30280), 16_000, 5, 15, 90);
        update(guide, p(7.320155, 80.30294), 17_000, 5, 15, 90);
        check(guide.state() == State.OFF_ROUTE && guide.traveled() == progress, "reroute only after multiple independent good fixes");
        update(guide, p(7.32, 80.30306), 18_000, 5, 15, 270);
        check(guide.state() == State.OFF_ROUTE && guide.traveled() == progress, "backward travel doesn't advance on matching coordinates");
        update(guide, p(7.32, 80.30320), 19_000, 5, 15, 90);
        check(guide.state() == State.ON_ROUTE && guide.traveled() > progress, "recover when the driver is back on route");

        Point first = p(7.32, 80.303), end = p(7.32, 80.3037);
        Route shortDrive = LankaRouter.route(map, first, end);
        LankaGuidance arrivals = new LankaGuidance(map, shortDrive, 1000);
        update(arrivals, first, 1000, 5, 11, 90);
        update(arrivals, p(7.32, 80.3032), 3000, 5, 11, 90);
        update(arrivals, p(7.32, 80.3035), 5500, 5, 11, 90);
        update(arrivals, p(7.32, 80.30362), 6700, 5, 11, 90);
        check(arrivals.state() == State.ON_ROUTE, "one near-end fix isn't arrival");
        update(arrivals, p(7.32, 80.30368), 7700, 5, 6, 90);
        check(arrivals.state() == State.ARRIVED, "confirm arrival on the route");
        Route loopback = LankaRouter.route(map, first, p(7.32011, 80.303));
        LankaGuidance noJump = new LankaGuidance(map, loopback, 1000);
        update(noJump, first, 1000, 5, 12, 90);
        update(noJump, p(7.32, 80.3031), 2000, 5, 12, 90);
        check(loopback.meters > 600 && noJump.state() == State.ON_ROUTE && noJump.traveled() < 20, "don't jump to an adjacent return leg or arrive early");
    }

    private static void shortestCarRoute(LankaMap map) throws IOException {
        Point west = p(7.55, 80.598), east = p(7.55, 80.612);
        Route shortRoute = LankaRouter.route(map, west, east);
        Route back = LankaRouter.route(map, east, west);
        check(shortRoute.meters > 1500 && shortRoute.meters < 1600, "minimize road distance, not driving time");
        check(shortRoute.steps.stream().anyMatch(s -> s.instruction.contains("Village Road")), "take the shorter mapped road");
        check(back.meters > shortRoute.meters + 450, "shortest route cannot drive against a one-way");
        check(back.steps.stream().anyMatch(s -> s.instruction.contains("High Road Bypass")), "take the longer legal bypass in reverse");
        check(back.seconds > 0 && shortRoute.seconds > back.seconds + 100, "estimate each route's travel time separately");
        Route gps = live(map, fix(west, 1000, 5, 10, 90), east);
        check(Math.abs(gps.meters - shortRoute.meters) < 1, "live GPS and reroutes use the same offline distance cost");
    }

    private static void maneuvers(LankaMap map) throws IOException {
        Point approach = p(7.35, 80.397);
        Route circle = LankaRouter.route(map, approach, p(7.35, 80.403));
        check(circle.steps.stream().anyMatch(s -> s.instruction.contains("take exit 2")), "numbered roundabout instruction before entry");
        check(circle.steps.stream().anyMatch(s -> s.instruction.contains("Exit the roundabout") && s.instruction.contains("Second Exit Road")), "specify the exit road");
        Route ambiguous = LankaRouter.route(map, approach, p(7.347, 80.40055));
        check(ambiguous.steps.stream().anyMatch(s -> s.instruction.equals("Enter the roundabout"))
                && ambiguous.steps.stream().noneMatch(s -> s.instruction.contains("take exit")), "omit numbering for ambiguous exit geometry");
        check(circle.steps.get(0).instruction.equals("Head east on Approach Road"), "initial cardinal direction and road");
        Step enter = circle.steps.get(1);
        check(circle.nextIndex(enter.at + 4) == 1 && circle.nextIndex(enter.at + 8) == 2, "hold the cue through the junction without delaying the next maneuver");
        check(LankaGuidance.turnLead(28) > LankaGuidance.turnLead(6), "longer reaction distance at highway speed");

        Place inn = map.search("Harbour Inn", null).get(0);
        Route ramp = LankaRouter.routeToPlace(map, p(7.38, 80.501), inn);
        check(ramp.end().lat == 7_379_600 && ramp.endGap > 38, "destination uses surface access, not nearby expressway travel lane");
        check(ramp.steps.stream().anyMatch(s -> s.instruction.equals("Take the exit toward Harbour")), "use mapped ramp destination sign");
        check(LankaRouter.route(map, p(7.38, 80.501), p(7.38, 80.508)).end().lat == 7_380_000, "intentional expressway pin still works");
        Route fork = LankaRouter.route(map, p(7.4, 80.497), p(7.3986, 80.50315));
        check(fork.steps.stream().anyMatch(s -> s.instruction.startsWith("Keep right") && s.instruction.contains("Branch Road")), "shallow fork separated from standard turn");
    }

    private static void compatibility(File dir, File pack) throws IOException {
        LankaMap old = LankaMap.open(new File(dir, "legacy.vlk"));
        check(!old.enhancedIndex && old.search("legacy village", null).get(0).locality.isEmpty(), "preserve existing 1.7.0 and 1.7.1 packs");
        check(LankaRouter.route(old, p(6.9, 79.9001), p(6.9, 79.9009)).meters > 85, "route on a legacy pack");
        byte[] original = Files.readAllBytes(pack.toPath());
        File bad = new File(dir, "truncated-map.vlk");
        Files.write(bad.toPath(), Arrays.copyOf(original, original.length - 1));
        try { LankaMap.open(bad); throw new AssertionError("opened a partial search index"); }
        catch (IOException expected) { /* Install validation rejects incomplete packs. */ }
    }
}
