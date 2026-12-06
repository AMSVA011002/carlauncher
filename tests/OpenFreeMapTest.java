import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.zip.GZIPOutputStream;

import lk.vezel.console.basemap.OpenFreeMapTile;
import lk.vezel.console.basemap.OpenFreeMapTile.Layer;
import lk.vezel.console.basemap.OpenFreeMapTile.Tile;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

public final class OpenFreeMapTest {
    public static void main(String[] args) throws IOException {
        Point colombo = Point.of(6.9271, 79.8612);
        List<Tile> detail = OpenFreeMapTile.visible(Point.of(6.931, 79.856), Point.of(6.92, 79.875), .015);
        check(detail.size() >= 1 && detail.size() <= OpenFreeMapTile.MAX_VISIBLE, "bounded visible tile plan");
        Tile center = detail.stream().filter(t -> t.lon(0) <= colombo.lon && t.lon(1) > colombo.lon
                && t.lat(0) >= colombo.lat && t.lat(1) < colombo.lat).findFirst().orElseThrow(AssertionError::new);
        check(center.z == 14 && center.x == 11826 && center.y == 7875, "Web Mercator XYZ for Colombo");
        check(center.url().equals("https://tiles.openfreemap.org/planet/latest/14/11826/7875.pbf"), "requests only tile coordinates from the OpenFreeMap host");
        for (Tile t : detail) {
            check(t.lat(0) > t.lat(1) && t.lon(0) < t.lon(1), "north-up projection");
            if (t.x == center.x + 1) check(t.lon(0) == center.lon(1), "no seam between adjacent tiles");
        }
        check(OpenFreeMapTile.visible(Point.of(51.6, -.2), Point.of(51.4, .2), .001).isEmpty(), "don't fetch outside Sri Lanka");
        List<Tile> zoomedOut = OpenFreeMapTile.visible(new Point(LankaRegion.NORTH, LankaRegion.WEST),
                new Point(LankaRegion.SOUTH, LankaRegion.EAST), .023);
        check(!zoomedOut.isEmpty() && zoomedOut.size() <= OpenFreeMapTile.MAX_VISIBLE && zoomedOut.get(0).z < 12,
                "lower source zoom rather than overfetch a huge viewport");
        for (double zoom : new double[]{.00017, .00065, .003, .027}) checkAlignment(zoom);

        byte[] primary = feature(2, ints(0, 0), 9, 0, 0, 18, 28, 18, 39, 12);
        byte[] rail = feature(2, ints(0, 1), 9, 400, 0, 10, 0, 300);
        // Two rings: an outer polygon and a hole in reverse winding. Include buffered coordinates.
        byte[] water = feature(3, null, 9, 19, 19, 26, 220, 0, 0, 220, 219, 0, 15,
                9, 80, 139, 26, 0, 40, 40, 0, 0, 39, 15);
        byte[] tile = concat(field(3, layer("transportation", concat(field(2, primary), field(2, rail)), "primary", "rail")),
                field(3, layer("water", field(2, water))), field(3, layer("poi", field(2, new byte[]{(byte) 255}))));
        Counter shapes = decode(tile);
        check(shapes.points.equals(Arrays.asList("PRIMARY:M:0,0", "PRIMARY:L:14,9", "PRIMARY:L:-6,15",
                "WATER:M:-10,-10", "WATER:L:100,-10", "WATER:L:100,100", "WATER:L:-10,100", "WATER:Z",
                "WATER:M:30,30", "WATER:L:30,50", "WATER:L:50,50", "WATER:L:50,30", "WATER:Z")),
                "decode buffered lines, signed deltas, style classes, and polygon holes; ignore rail and POIs");
        check(decode(gzip(tile)).points.equals(shapes.points), "raw and compressed tile bodies match");
        // OpenFreeMap's empty tiles are HTTP 200 with an empty body, not failed downloads.
        check(decode(new byte[0]).points.isEmpty(), "empty sea tile succeeds without detail");
        check(decode(gzip(new byte[0])).points.isEmpty(), "empty gzipped tile succeeds");
        check(decode(field(3, layer("place", new byte[0]))).points.isEmpty(), "no supported layers is valid");
        rejects(Arrays.copyOf(tile, tile.length - 1));
        rejects(field(3, layer("transportation", field(2, feature(2, ints(0, 2), 9, 0, 0, 10, 8, 6)), "primary")));
        rejects(field(3, layer("water", field(2, feature(3, null, 9, 0, 0, 15)))));
        rejects(field(3, layer("water", field(2, feature(3, null, 9, 400_000, 0, 26, 20, 0, 0, 20, 19, 0, 15)))));
        rejects(new byte[1024 * 1024 + 1]);
        rejects(gzip(new byte[2 * 1024 * 1024 + 1]));
        int[] tooManyPoints = new int[4 + 2 * 48_000];
        tooManyPoints[0] = 9; tooManyPoints[3] = (48_000 << 3) | 2; // One move plus 48,000 line vertices.
        rejects(field(3, layer("waterway", field(2, feature(2, null, tooManyPoints)))));
        Thread.currentThread().interrupt();
        try { rejects(tile); } finally { Thread.interrupted(); }

        Properties palette = new Properties();
        try (FileInputStream file = new FileInputStream("shared/navigation/openfreemap-style.properties")) { palette.load(file); }
        for (String style : Arrays.asList("day", "night")) {
            for (Layer layer : Layer.values()) color(palette, style + "." + layer.name().toLowerCase(Locale.ROOT));
            for (String name : Arrays.asList("ground", "casing", "major_casing")) color(palette, style + "." + name);
        }
        check(!palette.getProperty("day.water").equals(palette.getProperty("night.water")), "Liberty and Dark palettes differ");
        System.out.println("OpenFreeMap XYZ alignment, MVT layers, empty tiles, decode limits and day/night palette tests passed.");
    }

    private static void checkAlignment(double dpZoom) {
        Point center = Point.of(6.801, 79.891);
        Point pin = Point.of(6.80215, 79.89031);
        double scaleX = dpZoom * LankaRegion.LONGITUDE_SCALE;
        Point nw = new Point(center.lat + (int) (225 / dpZoom), center.lon - (int) (500 / scaleX));
        Point se = new Point(center.lat - (int) (225 / dpZoom), center.lon + (int) (500 / scaleX));
        List<Tile> viewport = OpenFreeMapTile.visible(nw, se, dpZoom);
        check(!viewport.isEmpty() && viewport.size() <= OpenFreeMapTile.MAX_VISIBLE, "viewport tile budget");
        int n = 1 << viewport.get(0).z;
        double x = n * (pin.lon / 360_000_000d + .5);
        double sine = Math.sin(Math.toRadians(pin.lat / 1e6));
        double y = n * (.5 - Math.log((1 + sine) / (1 - sine)) / (4 * Math.PI));
        Tile tile = viewport.stream().filter(t -> t.x == (int) x && t.y == (int) y).findFirst().orElseThrow(AssertionError::new);
        int tileX = (int) Math.round((x - tile.x) * 4096), tileY = (int) Math.round((y - tile.y) * 4096);
        double savedX = (pin.lon - center.lon) * scaleX, savedY = (center.lat - pin.lat) * dpZoom;
        double onlineX = (tile.lon(tileX / 4096d) - center.lon) * scaleX;
        double onlineY = (center.lat - tile.lat(tileY / 4096d)) * dpZoom;
        check(Math.hypot(onlineX - savedX, onlineY - savedY) < .25, "online geometry aligns to saved pin/tap grid");
    }

    private static void color(Properties palette, String name) {
        check(palette.getProperty(name, "").matches("#[0-9a-f]{6}"), "bundled OpenFreeMap color: " + name);
    }
    private static final class Counter implements OpenFreeMapTile.Geometry {
        final List<String> points = new ArrayList<>();
        @Override public void move(Layer layer, int extent, int x, int y) { put(layer, extent, x, y, 'M'); }
        @Override public void line(Layer layer, int extent, int x, int y) { put(layer, extent, x, y, 'L'); }
        @Override public void close(Layer layer) { points.add(layer + ":Z"); }
        private void put(Layer layer, int extent, int x, int y, char command) {
            check(extent == 4096, "layer extent"); points.add(layer + ":" + command + ":" + x + "," + y);
        }
    }
    private static Counter decode(byte[] content) throws IOException {
        Counter counter = new Counter(); OpenFreeMapTile.read(new ByteArrayInputStream(content), counter); return counter;
    }
    private static void rejects(byte[] content) throws IOException {
        try { decode(content); }
        catch (IOException expected) { return; }
        throw new AssertionError("invalid tile was accepted");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static byte[] layer(String name, byte[] features, String... values) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        write(body, concat(features, field(1, text(name)), number(5, 4096), number(15, 2)));
        if (values.length != 0) write(body, field(3, text("class")));
        for (String value : values) write(body, field(4, field(1, text(value))));
        return body.toByteArray();
    }
    private static byte[] feature(int type, byte[] tags, int... geometry) {
        return concat(tags == null ? new byte[0] : field(2, tags), number(3, type), field(4, ints(geometry)));
    }
    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) { gzip.write(bytes); }
        return out.toByteArray();
    }
    private static byte[] text(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static byte[] field(int number, byte[] contents) { return concat(ints(number * 8 + 2, contents.length), contents); }
    private static byte[] number(int number, int value) { return ints(number * 8, value); }
    private static byte[] ints(int... values) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int n : values) { while (n > 127) { b.write(128 | (n & 127)); n >>>= 7; } b.write(n); }
        return b.toByteArray();
    }
    private static byte[] concat(byte[]... chunks) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] chunk : chunks) write(out, chunk);
        return out.toByteArray();
    }
    private static void write(ByteArrayOutputStream out, byte[] chunk) { out.write(chunk, 0, chunk.length); }
}
