package lk.vezel.console.basemap;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;

import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

/** Only the OpenMapTiles geometry used by Vezel's lightweight basemap; never a routing input. */
public final class OpenFreeMapTile {
    public static final int MAX_VISIBLE = 12;
    private static final int MIN_ZOOM = 6, MAX_ZOOM = 14;
    private static final int WIRE_LIMIT = 1024 * 1024, TILE_LIMIT = 2 * WIRE_LIMIT, POINT_LIMIT = 48_000;
    private static final String URL = "https://tiles.openfreemap.org/planet/latest/";

    public enum Layer {
        URBAN, WOOD, PARK, WATER, BUILDING, RIVER, PATH, LOCAL, REGIONAL, PRIMARY, MOTORWAY;
        public boolean area() { return ordinal() <= BUILDING.ordinal(); }
        public boolean road() { return ordinal() >= LOCAL.ordinal(); }
    }

    public interface Geometry {
        void move(Layer layer, int extent, int x, int y);
        void line(Layer layer, int extent, int x, int y);
        void close(Layer layer);
    }

    public static final class Tile {
        public final int z, x, y;
        private final int count;
        Tile(int z, int x, int y) { this.z = z; this.x = x; this.y = y; count = 1 << z; }
        public String url() { return URL + z + "/" + x + "/" + y + ".pbf"; }
        public double lon(double offset) { return ((x + offset) * 360d / count - 180) * 1e6; }
        public double lat(double offset) { return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2d * (y + offset) / count)))) * 1e6; }
        @Override public int hashCode() { return ((z * 31) + x) * 31 + y; }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Tile)) return false;
            Tile key = (Tile) o;
            return x == key.x && y == key.y && z == key.z;
        }
    }

    /** XYZ tiles for the visible Sri Lanka rectangle only. A large screen uses a coarser tile level. */
    public static List<Tile> visible(Point nw, Point se, double dpPerMicrodegree) {
        int west = Math.max(nw.lon, LankaRegion.WEST), east = Math.min(se.lon, LankaRegion.EAST);
        int north = Math.min(nw.lat, LankaRegion.NORTH), south = Math.max(se.lat, LankaRegion.SOUTH);
        if (west >= east || north <= south || !(dpPerMicrodegree > 0)) return Collections.emptyList();
        int desired = (int) Math.floor(Math.log(dpPerMicrodegree * 360_000_000d / 256) / Math.log(2));
        for (int z = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, desired)); z >= MIN_ZOOM; z--) {
            int n = 1 << z;
            int left = (int) Math.floor((west / 360_000_000d + .5) * n), right = (int) Math.floor((east / 360_000_000d + .5) * n);
            int top = row(north, n), bottom = row(south, n);
            if ((right - left + 1) * (bottom - top + 1) > MAX_VISIBLE) continue;
            List<Tile> keys = new ArrayList<>();
            for (int y = top; y <= bottom; y++) for (int x = left; x <= right; x++) keys.add(new Tile(z, x, y));
            return keys;
        }
        return Collections.emptyList();
    }

    private static int row(int lat, int n) {
        double radians = Math.toRadians(lat / 1e6);
        return (int) Math.floor((1 - Math.log(Math.tan(radians) + 1 / Math.cos(radians)) / Math.PI) * n / 2);
    }

    /** Bound both the response and its inflated size. Tiles may be served gzip-encoded or raw. */
    public static void read(InputStream response, Geometry sink) throws IOException {
        byte[] data = readBounded(response, WIRE_LIMIT);
        if (data.length >= 2 && data[0] == 31 && (data[1] & 255) == 139) {
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data))) { data = readBounded(gzip, TILE_LIMIT); }
        }
        Proto message = new Proto(data, 0, data.length);
        Budget budget = new Budget();
        while (message.more()) {
            int tag = message.tag();
            if (tag == 26) readLayer(message.block(), sink, budget);
            else message.skip(tag);
        }
    }

    private static byte[] readBounded(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] bytes = new byte[8192];
        for (;;) {
            interrupted();
            int count = in.read(bytes);
            if (count == -1) break;
            if (count > limit - out.size()) throw bad();
            out.write(bytes, 0, count);
        }
        return out.toByteArray();
    }

    private static void readLayer(Proto p, Geometry sink, Budget budget) throws IOException {
        String name = "";
        int extent = 4096, version = 1, classKey = -1, keys = 0;
        Proto scan = p.copy();
        while (scan.more()) {
            int t = scan.tag();
            if (t == 10) name = scan.text();
            else if (t == 40) extent = scan.integer();
            else if (t == 120) version = scan.integer();
            else if (t == 26) { if ("class".equals(scan.text())) classKey = keys; keys++; }
            else scan.skip(t);
        }
        if (!supported(name)) return;
        if (extent < 1 || extent > 32768 || version < 1 || version > 2) throw bad();
        // Places/native labels stay in the saved map, so most tile value dictionaries aren't needed.
        if (!"landuse".equals(name) && !"landcover".equals(name) && !"transportation".equals(name)) classKey = -1;
        List<String> values = new ArrayList<>();
        if (classKey >= 0) {
            scan = p.copy();
            while (scan.more()) {
                int t = scan.tag();
                if (t == 34) {
                    Proto v = scan.block(); String value = "";
                    while (v.more()) { int vt = v.tag(); if (vt == 10) value = v.text(); else v.skip(vt); }
                    if (values.size() >= 16_384) throw bad();
                    values.add(value);
                } else scan.skip(t);
            }
        }
        while (p.more()) {
            int t = p.tag();
            if (t == 18) {
                if ((budget.features++ & 255) == 0) interrupted();
                Proto item = p.block();
                // Dense footprints are less important than roads on the head unit.
                if (!"building".equals(name) || budget.buildings++ < 2400) feature(item, name, extent, classKey, values, sink, budget);
            } else p.skip(t);
        }
    }

    private static boolean supported(String name) {
        switch (name) {
            case "landuse": case "landcover": case "park": case "water": case "waterway":
            case "building": case "transportation": return true;
            default: return false;
        }
    }

    private static void feature(Proto f, String source, int extent, int classKey, List<String> values, Geometry sink, Budget budget) throws IOException {
        int type = 0;
        String category = "";
        Proto geometry = null;
        while (f.more()) {
            int t = f.tag();
            if (t == 24) type = f.integer();
            else if (t == 34) geometry = f.block();
            else if (t == 18) {
                Proto tags = f.block();
                if (classKey >= 0) while (tags.more()) {
                    int key = tags.integer(), value = tags.integer();
                    if (key == classKey) {
                        if (value >= values.size()) throw bad();
                        category = values.get(value);
                    }
                }
            } else f.skip(t);
        }
        Layer layer = layer(source, category, type);
        if (geometry == null || layer == null) return;
        int points = 0;
        long x = 0, y = 0;
        while (geometry.more()) {
            int command = geometry.integer(), op = command & 7, count = command >>> 3;
            if (count < 1 || count > POINT_LIMIT) throw bad();
            if (op == 7) {
                if (!layer.area() || count != 1 || points < 3) throw bad();
                sink.close(layer); points = 0;
            } else {
                if (op == 1) {
                    if (count != 1 || (layer.area() && points != 0) || points == 1) throw bad();
                    points = 0;
                } else if (op != 2 || points == 0) throw bad();
                if ((budget.points += count) > POINT_LIMIT) throw bad();
                for (int i = 0; i < count; i++) {
                    if ((i & 1023) == 0) interrupted();
                    x += geometry.signed(); y += geometry.signed();
                    // MVT permits buffered geometry outside the tile; reject unreasonable coordinates.
                    if (Math.abs(x) > extent * 8 || Math.abs(y) > extent * 8) throw bad();
                    if (op == 1) sink.move(layer, extent, (int) x, (int) y);
                    else sink.line(layer, extent, (int) x, (int) y);
                    points++;
                }
            }
        }
        if (layer.area() ? points != 0 : points < 2) throw bad();
    }

    private static Layer layer(String source, String value, int type) {
        if (type == 3) {
            switch (source) {
                case "landuse":
                    switch (value) {
                        case "park": case "cemetery": case "pitch": return Layer.PARK;
                        case "residential": case "commercial": case "industrial": return Layer.URBAN;
                        default: return null;
                    }
                case "landcover":
                    if ("wood".equals(value)) return Layer.WOOD;
                    if ("grass".equals(value)) return Layer.PARK;
                    return null;
                case "park": return Layer.PARK;
                case "water": return Layer.WATER;
                case "building": return Layer.BUILDING;
                default: return null;
            }
        }
        if (type != 2) return null;
        if ("waterway".equals(source)) return Layer.RIVER;
        if (!"transportation".equals(source)) return null;
        switch (value) {
            case "motorway": case "motorway_link": case "trunk": case "trunk_link": return Layer.MOTORWAY;
            case "primary": case "primary_link": return Layer.PRIMARY;
            case "secondary": case "secondary_link": case "tertiary": case "tertiary_link": return Layer.REGIONAL;
            case "minor": case "service": case "residential": case "unclassified": return Layer.LOCAL;
            case "path": case "track": return Layer.PATH;
            default: return null;
        }
    }

    private static final class Budget { int points, features, buildings; }
    private static IOException bad() { return new IOException("Invalid or oversized vector tile"); }
    private static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static final class Proto {
        final byte[] data;
        final int end;
        int at;
        Proto(byte[] data, int start, int end) { this.data = data; this.at = start; this.end = end; }
        Proto copy() { return new Proto(data, at, end); }
        boolean more() { return at < end; }
        Proto block() throws IOException {
            int size = integer(), start = at;
            advance(size);
            return new Proto(data, start, at);
        }
        String text() throws IOException {
            Proto b = block();
            return b.end - b.at <= 128 ? new String(b.data, b.at, b.end - b.at, java.nio.charset.StandardCharsets.UTF_8) : "";
        }
        private void advance(int size) throws IOException { if (size < 0 || size > end - at) throw bad(); at += size; }
        void skip(int t) throws IOException {
            switch (t & 7) {
                case 0: varint(); break;
                case 1: advance(8); break;
                case 2: advance(integer()); break;
                case 5: advance(4); break;
                default: throw bad();
            }
        }
        int tag() throws IOException { int tag = integer(); if (tag < 8) throw bad(); return tag; }
        int integer() throws IOException { long v = varint(); if (v < 0 || v > Integer.MAX_VALUE) throw bad(); return (int) v; }
        long signed() throws IOException { long v = varint(); if (v < 0 || v > 0xffffffffL) throw bad(); return (v >>> 1) ^ -(v & 1); }
        long varint() throws IOException {
            long v = 0;
            for (int shift = 0; shift < 64 && more(); shift += 7) {
                int b = data[at++] & 255;
                if (shift == 63 && b > 1) throw bad();
                v |= (long) (b & 127) << shift;
                if (b < 128) return v;
            }
            throw bad();
        }
    }

    private OpenFreeMapTile() {}
}
