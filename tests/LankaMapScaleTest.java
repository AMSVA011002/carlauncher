package lk.vezel.console;

import java.util.List;

import lk.vezel.console.basemap.OpenFreeMapTile;
import lk.vezel.console.basemap.OpenFreeMapTile.Tile;
import lk.vezel.console.nav.LankaRegion.Point;

public final class LankaMapScaleTest {
    public static void main(String[] args) {
        for (float density : new float[]{.75f, 1f, 1.33125f, 1.5f, 2f, 3f}) {
            double overview = Math.min(420 * density / 4_500_000d, 670 * density / 3_800_000d);
            double zoom = overview;
            for (int i = 0; i < 32; i++) zoom = LankaMapScale.clampZoom(zoom * 1.65, overview, density);
            check(LankaMapScale.barMeters(zoom, density) == 50, "maximum button zoom shows 50 m");
            check(Math.abs(LankaMapScale.barPixels(50, zoom) / density - 74) < 1e-9, "ruler actually spans 50 m of map");
            check(LankaMapScale.clampZoom(zoom * 10, overview, density) == zoom, "pinch cannot go past maximum");
            double wider = LankaMapScale.clampZoom(zoom / 3, overview, density);
            check(wider < zoom && LankaMapScale.barMeters(wider, density) == 100, "zoom out retains a larger scale");
            check(LankaMapScale.clampZoom(0, overview, density) == overview, "island overview still reachable");

            // Colombo at the closest zoom: overzoom existing tiles rather than ask for z15+.
            List<Tile> keys = OpenFreeMapTile.visible(Point.of(6.929, 79.858), Point.of(6.925, 79.864), zoom / density);
            check(!keys.isEmpty() && keys.size() <= OpenFreeMapTile.MAX_VISIBLE, "closest zoom has a bounded tile plan");
            for (Tile key : keys) check(key.z == 14, "closest zoom uses existing OpenFreeMap z14 data");
        }
        System.out.println("True 50 m map zoom, island zoom-out and closest OpenFreeMap tile plan passed at six screen densities.");
    }

    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); }
}
