package lk.vezel.console.nav;

/** Fixed download extent and a local, north-up projection. Coordinates are integer microdegrees. */
public final class LankaRegion {
    public static final int SOUTH = 5_600_000, NORTH = 10_100_000, WEST = 79_100_000, EAST = 82_700_000;
    public static final double LONGITUDE_SCALE = .9905;
    public static final double METERS_PER_UNIT = .111195;
    // Sri Lanka extract clip ring (Geofabrik). Its western edge excludes mainland India.
    private static final int[] Y = {5647086, 8970482, 9148405, 9422493, 9551513, 9931044, 10071530, 9999536, 5621275};
    private static final int[] X = {79164160, 79360760, 79448230, 79482470, 79365970, 79650470, 80065450, 81333050, 82646120};

    private LankaRegion() {}

    public static final class Point {
        public final int lat, lon;
        public Point(int lat, int lon) { this.lat = lat; this.lon = lon; }
        public static Point of(double lat, double lon) {
            if (!(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180)) return null;
            return new Point((int) Math.round(lat * 1e6), (int) Math.round(lon * 1e6));
        }
        public boolean covered() { return contains(lat, lon); }
    }

    /** Same coverage used to clip online map detail; callers cannot mutate the region. */
    public static Point[] clipRing() {
        Point[] ring = new Point[Y.length];
        for (int i = 0; i < ring.length; i++) ring[i] = new Point(Y[i], X[i]);
        return ring;
    }

    static boolean contains(int lat, int lon) {
        if (lat < SOUTH || lat > NORTH || lon < WEST || lon > EAST) return false;
        boolean inside = false;
        for (int i = 0, j = X.length - 1; i < X.length; j = i++) {
            if ((Y[i] > lat) != (Y[j] > lat)
                    && lon < X[i] + (double) (X[j] - X[i]) * (lat - Y[i]) / (Y[j] - Y[i])) inside = !inside;
        }
        return inside;
    }

    public static float meters(Point a, Point b) { return meters(a.lat, a.lon, b.lat, b.lon); }
    public static float meters(int y, int x, int y2, int x2) {
        return (float) (Math.hypot((double) y2 - y, (x2 - (double) x) * LONGITUDE_SCALE) * METERS_PER_UNIT);
    }

    static double fraction(Point point, int y, int x, int y2, int x2) {
        double dx = (x2 - x) * LONGITUDE_SCALE, dy = y2 - y;
        double norm = dx * dx + dy * dy;
        if (norm == 0) return 0;
        return Math.max(0, Math.min(1, ((point.lon - x) * LONGITUDE_SCALE * dx + (point.lat - y) * dy) / norm));
    }

    static int interpolate(int a, int b, double fraction) { return a + (int) Math.round((b - a) * fraction); }
    static double heading(int y, int x, int y2, int x2) { return Math.atan2((x2 - x) * LONGITUDE_SCALE, y2 - y); }
    static float bearing(int y, int x, int y2, int x2) { return (float) ((Math.toDegrees(heading(y, x, y2, x2)) + 360) % 360); }
    public static float bearing(Point from, Point to) { return bearing(from.lat, from.lon, to.lat, to.lon); }
    public static boolean validBearing(float degrees) { return degrees >= 0 && degrees <= 360; }
    static float angle(float a, float b) { return Math.abs((a - b + 540) % 360 - 180); }
}
