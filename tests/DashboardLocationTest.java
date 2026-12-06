package lk.vezel.console;

import java.io.File;

import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion.Point;

public final class DashboardLocationTest {
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        LankaMap map = LankaMap.open(new File(dir, "map.vlk"));
        DashboardLocation location = new DashboardLocation();
        Point fix = DashboardCamera.precisePoint(6.9002, 79.902, 9.1f);

        location.show();
        check(location.expanded() && location.lookupPoint() == null && !location.camera.hasFix()
                && location.coordinates().isEmpty(), "tapping before the first fix waits instead of using the sample location");
        location.position(fix, 296, 9.1f);
        check(location.camera.center() == fix && location.camera.scaleMeters() == 50 && location.camera.rotation() == -296,
                "the next live fix centers and zooms without losing the heading");
        check(location.lookupPoint() == fix && location.coordinates().equals("6.90020, 79.90200") && location.accuracy() == 10,
                "coordinates and accuracy are available even before loading the offline map");
        LankaMap.Nearby near = map.nearby(location.lookupPoint());
        location.resolved(fix, near);
        check(location.road().equals("Lake Road") && location.locality().equals("Lake Junction"),
                "nearby street and locality from the saved map");
        check(location.lookupPoint() == null && location.camera.center() == fix,
                "name lookup neither repeats at rest nor snaps the position to a road");

        Point smallMove = Point.of(6.9003, 79.902);
        location.position(smallMove, -1, 6);
        check(location.lookupPoint() == null && location.road().equals("Lake Road")
                && location.coordinates().equals("6.90030, 79.90200") && location.accuracy() == 6,
                "only names, not coordinates or accuracy, are cached for small movements");
        Point next = Point.of(6.903, 79.903);
        location.position(next, 90, 10);
        location.resolved(fix, near);
        check(location.lookupPoint() == next && location.road().isEmpty() && location.locality().isEmpty(),
                "movement removes previous names and rejects a late lookup for an old position");
        LankaMap.Nearby areaOnly = map.nearby(next);
        check(areaOnly.road.isEmpty() && areaOnly.locality.equals("Lake Junction"), "do not guess a street far from road geometry");
        location.resolved(next, areaOnly);
        location.position(null, -1, 0);
        location.resolved(next, areaOnly);
        check(location.expanded() && !location.camera.hasFix() && location.camera.center() == next
                && location.coordinates().isEmpty() && location.locality().isEmpty() && location.lookupPoint() == null,
                "stale fix retains only the camera and waiting UI, not position details or a late name");

        Point outside = Point.of(-30, -150);
        location.position(outside, 0, 7);
        check(location.camera.hasFix() && location.camera.center() == outside && location.lookupPoint() == null
                && location.coordinates().equals("-30.00000, -150.00000"), "no coverage does not hide a valid fix");
        check(map.nearby(outside).road.isEmpty() && map.nearby(outside).locality.isEmpty(), "no country labels for an outside fix");
        location.position(fix, 30, 9);
        check(location.hide() && !location.expanded() && location.lookupPoint() == null && location.camera.center() == fix,
                "close only the details, not auto-follow");
        location.resolved(fix, near);
        check(location.road().isEmpty(), "closed details ignore late work");
        location.show();
        check(location.lookupPoint() == fix, "another tap uses current position");
        location.resolved(fix, null);
        check(location.lookupPoint() == null && location.road().isEmpty(), "failed lookup is not retried every frame");
        location.clear();
        check(location.coordinates().isEmpty() && location.camera.center() == null && location.lookupPoint() == null,
                "leaving Home clears the fix and names");

        LankaMap legacy = LankaMap.open(new File(dir, "legacy.vlk"));
        LankaMap.Nearby legacyNearby = legacy.nearby(Point.of(6.9001, 79.9004));
        check(legacyNearby.road.equals("Legacy Road") && legacyNearby.locality.equals("Legacy Village"),
                "nearby names use the existing map format, including older packs");
        LankaMap.Nearby missing = map.nearby(Point.of(8.1, 80.1));
        check(missing.road.isEmpty() && missing.locality.isEmpty(), "do not invent names where the saved map is empty");
        System.out.println("Home locate waits for a fresh fix, uses the true position at 50 m, and shows bounded offline names and accuracy.");
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
