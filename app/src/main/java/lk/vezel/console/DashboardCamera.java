package lk.vezel.console;

import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

/** Home-only camera in design pixels. The cached road geometry is not the GPS position. */
final class DashboardCamera {
    static final int LEFT = 20, TOP = 79, RIGHT = 1004, BOTTOM = 518, X = 512, Y = 310;
    static final int SAMPLE_METERS = 200, FOLLOW_METERS = 50;
    static final double SAMPLE_ZOOM = .035, FOLLOW_ZOOM = SAMPLE_ZOOM * SAMPLE_METERS / FOLLOW_METERS;
    static final int REQUERY_METERS = 120;

    // The farthest corner can be in any direction after rotation. Include GPS travel between queries.
    private static final double VIEW_RADIUS = Math.hypot(Math.max(X - LEFT, RIGHT - X), Math.max(Y - TOP, BOTTOM - Y));
    static final int QUERY_LAT = (int) Math.ceil((VIEW_RADIUS + 12) / FOLLOW_ZOOM + REQUERY_METERS / LankaRegion.METERS_PER_UNIT);
    static final int QUERY_LON = (int) Math.ceil(QUERY_LAT / LankaRegion.LONGITUDE_SCALE);

    private Point center;
    private boolean live, directed;
    private int course = -1;

    static Point precisePoint(double lat, double lon, float accuracy) {
        return accuracy >= 0 && accuracy <= 55 ? Point.of(lat, lon) : null;
    }

    void position(Point point, int heading) {
        live = point != null;
        directed = live && LankaRegion.validBearing(heading);
        if (!live) return; // Retain the last camera, but never show a stale position as live.
        center = point;
        if (directed) course = heading % 360;
    }

    void clear() {
        center = null;
        live = directed = false;
        course = -1;
    }

    Point center() { return center; }
    boolean hasFix() { return live; }
    boolean hasCourse() { return directed; }
    float rotation() { return course < 0 ? 0 : -course; }
    double zoom() { return center == null ? SAMPLE_ZOOM : FOLLOW_ZOOM; }
    int scaleMeters() { return center == null ? SAMPLE_METERS : FOLLOW_METERS; }

    boolean needsRoads(Point origin) {
        return center != null && (origin == null || LankaRegion.meters(origin, center) > REQUERY_METERS);
    }

    // Move cached paths into the exact GPS frame before rotating about the centered vehicle.
    float dx(Point origin) { return east(origin.lon, center, FOLLOW_ZOOM); }
    float dy(Point origin) { return south(origin.lat, center, FOLLOW_ZOOM); }

    static float east(int lon, Point origin, double zoom) {
        return (float) ((lon - origin.lon) * LankaRegion.LONGITUDE_SCALE * zoom);
    }

    static float south(int lat, Point origin, double zoom) {
        return (float) ((origin.lat - lat) * zoom);
    }
}
