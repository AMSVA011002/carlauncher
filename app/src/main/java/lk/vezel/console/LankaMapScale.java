package lk.vezel.console;

import static lk.vezel.console.nav.LankaRegion.METERS_PER_UNIT;

/** North-up map ruler and its matching zoom limit, independent of the selected basemap. */
final class LankaMapScale {
    private static final double BAR_DP = 74, FINEST_METERS = 50;

    private LankaMapScale() {}

    static double clampZoom(double requested, double minimum, float density) {
        double maximum = BAR_DP * density * METERS_PER_UNIT / FINEST_METERS;
        return Math.min(maximum, Math.max(minimum, requested));
    }

    static double barMeters(double zoom, float density) {
        // Keep rounding noise at the zoom limit from dropping the nominal 50 m to 20 m.
        double available = Math.max(FINEST_METERS, BAR_DP * density * METERS_PER_UNIT / zoom);
        double order = Math.pow(10, Math.floor(Math.log10(available)));
        return (available >= 5 * order ? 5 : available >= 2 * order ? 2 : 1) * order;
    }

    static double barPixels(double meters, double zoom) { return meters * zoom / METERS_PER_UNIT; }
}
