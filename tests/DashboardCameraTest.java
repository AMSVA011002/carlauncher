package lk.vezel.console;

import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

public final class DashboardCameraTest {
    public static void main(String[] args) {
        DashboardCamera camera = new DashboardCamera();
        Point first = DashboardCamera.precisePoint(6.80397, 79.89027, 10);
        check(first != null && first.covered(), "precise GPS can open the saved map");
        check(DashboardCamera.precisePoint(6, 80, 55.1f) == null, "weak fixes do not move the camera");
        check(DashboardCamera.precisePoint(6, 80, -1) == null && DashboardCamera.precisePoint(6, 80, Float.NaN) == null,
                "missing and invalid accuracy are rejected");
        check(DashboardCamera.precisePoint(Double.NaN, 80, 1) == null && DashboardCamera.precisePoint(6, 181, 1) == null,
                "invalid coordinates are rejected");
        check(camera.center() == null && !camera.hasFix() && camera.scaleMeters() == 200, "start at the sample scale");

        camera.position(first, -1);
        check(camera.center() == first && camera.hasFix() && !camera.hasCourse() && camera.rotation() == 0,
                "center the first fix without inventing a heading");
        check(camera.scaleMeters() == 50 && camera.zoom() > DashboardCamera.SAMPLE_ZOOM, "automatically zoom in to 50 m");
        near(LankaMapScale.barPixels(50, camera.zoom()), LankaMapScale.barPixels(200, DashboardCamera.SAMPLE_ZOOM),
                "keep the same ruler footprint while showing real distances");
        check(camera.needsRoads(null), "select local roads for the first position");

        Point next = new Point(first.lat + 135, first.lon + 205);
        camera.position(next, 90);
        check(camera.center() == next && !camera.needsRoads(first), "center the new GPS fix without rebuilding nearby roads");
        near(camera.dx(first) + DashboardCamera.east(next.lon, first, camera.zoom()), 0, "translate longitude to the actual fix");
        near(camera.dy(first) + DashboardCamera.south(next.lat, first, camera.zoom()), 0, "translate latitude to the actual fix");
        for (int bearing : new int[]{0, 45, 90, 180, 296, 359, 360, 1}) {
            camera.position(next, bearing);
            double northUp = Math.toRadians(bearing), turn = northUp + Math.toRadians(camera.rotation());
            check(camera.hasCourse(), "known compass heading");
            near(Math.sin(turn), 0, "heading is centered horizontally");
            near(-Math.cos(turn), -1, "direction of travel points up, not down");
        }
        Point far = new Point(first.lat + 1300, first.lon);
        camera.position(far, 296);
        check(camera.needsRoads(first), "refresh cached roads after travelling beyond the padding");
        camera.position(far, -1);
        check(!camera.hasCourse() && camera.rotation() == -296, "hold orientation on uncertain course");
        camera.position(null, -1);
        check(!camera.hasFix() && camera.center() == far && camera.scaleMeters() == 50 && camera.rotation() == -296,
                "stale fixes lose the live marker, not the last viewport");
        Point outside = DashboardCamera.precisePoint(12, 82, 9);
        camera.position(outside, 0);
        check(camera.hasFix() && camera.center() == outside && !outside.covered(), "show valid GPS even without road coverage");
        camera.clear();
        check(camera.center() == null && !camera.hasCourse() && !camera.hasFix() && camera.rotation() == 0,
                "clearing Home drops position and heading state");
        checkCoverage();
        System.out.println("Home GPS follow, true 50 m zoom, heading-up rotation, stale fixes and padded road coverage passed.");
    }

    private static void checkCoverage() {
        double pad = DashboardCamera.REQUERY_METERS / LankaRegion.METERS_PER_UNIT;
        for (int bearing = 0; bearing < 360; bearing++) {
            double angle = Math.toRadians(bearing), cos = Math.cos(angle), sin = Math.sin(angle);
            for (int cornerX : new int[]{DashboardCamera.LEFT, DashboardCamera.RIGHT}) {
                for (int cornerY : new int[]{DashboardCamera.TOP, DashboardCamera.BOTTOM}) {
                    double east = cornerX - DashboardCamera.X, south = cornerY - DashboardCamera.Y;
                    double x = (east * cos - south * sin) / DashboardCamera.FOLLOW_ZOOM;
                    double y = (east * sin + south * cos) / DashboardCamera.FOLLOW_ZOOM;
                    check(Math.abs(x) + pad <= DashboardCamera.QUERY_LON * LankaRegion.LONGITUDE_SCALE,
                            "cached longitudes cover corners at every heading and cache offset");
                    check(Math.abs(y) + pad <= DashboardCamera.QUERY_LAT,
                            "cached latitudes cover corners at every heading and cache offset");
                }
            }
        }
    }

    private static void near(double actual, double expected, String label) {
        check(Math.abs(actual - expected) < 1e-5, label + ": " + actual);
    }

    private static void check(boolean pass, String label) { if (!pass) throw new AssertionError(label); }
}
