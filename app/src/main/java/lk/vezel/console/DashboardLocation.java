package lk.vezel.console;

import java.util.Locale;

import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

/** Home's transient location details. The camera never uses a road or place as the GPS fix. */
final class DashboardLocation {
    private static final int REFRESH_METERS = 30;
    final DashboardCamera camera = new DashboardCamera();
    private boolean expanded;
    private int accuracy;
    private String coordinates = "";
    private Point resolvedAt;
    private LankaMap.Nearby nearby;

    void show() { expanded = true; }

    boolean hide() {
        if (!expanded) return false;
        expanded = false;
        forgetNames();
        return true;
    }

    boolean expanded() { return expanded; }
    String coordinates() { return coordinates; }
    int accuracy() { return accuracy; }
    String road() { return nearby == null ? "" : nearby.road; }
    String locality() { return nearby == null ? "" : nearby.locality; }

    void position(Point fix, int heading, float accuracyMeters) {
        Point before = camera.center();
        camera.position(fix, heading);
        if (fix == null) {
            coordinates = "";
            accuracy = 0;
            forgetNames();
            return;
        }
        if (before == null || before.lat != fix.lat || before.lon != fix.lon || coordinates.isEmpty()) {
            coordinates = String.format(Locale.ROOT, "%.5f, %.5f", fix.lat / 1e6, fix.lon / 1e6);
        }
        accuracy = (int) Math.ceil(accuracyMeters);
        if (resolvedAt != null && !usable(resolvedAt)) forgetNames();
    }

    Point lookupPoint() {
        return expanded && camera.hasFix() && camera.center().covered() && resolvedAt == null ? camera.center() : null;
    }

    void resolved(Point origin, LankaMap.Nearby result) {
        // The worker may have looked up a different fix by the time it finishes.
        if (!usable(origin)) return;
        resolvedAt = origin;
        nearby = result;
    }

    void clear() {
        camera.clear();
        coordinates = "";
        accuracy = 0;
        forgetNames();
    }

    private boolean usable(Point origin) {
        return expanded && camera.hasFix() && camera.center().covered() && LankaRegion.meters(origin, camera.center()) <= REFRESH_METERS;
    }

    private void forgetNames() {
        resolvedAt = null;
        nearby = null;
    }
}
