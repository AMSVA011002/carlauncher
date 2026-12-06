package lk.vezel.console.nav;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lk.vezel.console.nav.LankaRegion.Point;

/** Read-only, memory-mapped roads; only compact adjacency, spatial and name indices live on the heap. */
public final class LankaMap {
    private static final int CELL = 25_000;
    private static final int COLUMNS = (LankaRegion.EAST - LankaRegion.WEST) / CELL + 1;
    private static final int ROWS = (LankaRegion.NORTH - LankaRegion.SOUTH) / CELL + 1;
    private static final int CELLS = ROWS * COLUMNS;
    private final ByteBuffer data;
    private final int edgeOffset, shapeOffset;
    private final int vertices, edges;
    private final int[] major;
    final int[] junctions, arcs;
    private final int[] buckets, spatial;
    private final String[] names, keys;
    private final Place[] places, settlements;
    private final Map<Integer, List<Rule>> rules = new HashMap<>();
    public final long timestamp;
    public final boolean enhancedIndex;

    public interface Edges { void include(int edge); }

    public static final class Place {
        public final Point point;
        public final String title;
        public final int rank;
        public final String locality;
        final int name, firstAlias, secondAlias, area;
        Place(Point point, String title, String locality, int rank, int name, int a, int b, int area) {
            this.point = point; this.title = title; this.locality = locality; this.rank = rank;
            this.name = name; firstAlias = a; secondAlias = b; this.area = area;
        }
        public static Place pin(Point point) { return new Place(point, "Map pin", "", 7, 0, 0, 0, 0); }
        public String kind() {
            switch (rank) {
                case 0: return "City";
                case 1: return "Town";
                case 2: case 3: return "Locality";
                case 4: return "Place";
                case 5: return "Road";
                case 6: return "Address";
                default: return "Coordinates";
            }
        }
    }

    /** Nearby labels from the saved map, not a verified street address. */
    public static final class Nearby {
        public final String road, locality;
        private Nearby(String road, String locality) { this.road = road; this.locality = locality; }
    }

    static final class Snap {
        final int edge, directions;
        final Point point;
        final float along, gap, score;
        Snap(int edge, Point point, float along, float gap, int directions, float score) {
            this.edge = edge; this.point = point; this.along = along; this.gap = gap;
            this.directions = directions; this.score = score;
        }
        boolean allows(int arc) {
            return (directions & ((arc & 1) == 0 ? LankaCompiler.FORWARD : LankaCompiler.REVERSE)) != 0;
        }
    }

    private static final class Rule {
        final long from, to;
        final byte kind;
        Rule(long from, long to, byte kind) { this.from = from; this.to = to; this.kind = kind; }
    }

    public static LankaMap open(File file) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long size = input.length();
            if (size < LankaCompiler.HEADER_BYTES || size > OsmPbf.MAX_FILE) throw broken();
            try { return new LankaMap(input.getChannel().map(FileChannel.MapMode.READ_ONLY, 0L, size)); }
            catch (IllegalArgumentException | IndexOutOfBoundsException | java.nio.BufferUnderflowException invalid) { throw broken(); }
        }
    }

    private LankaMap(ByteBuffer data) throws IOException {
        this.data = data;
        int magic = data.getInt(0);
        if (magic != LankaCompiler.MAGIC && magic != LankaCompiler.LEGACY_MAGIC) throw broken();
        enhancedIndex = magic == LankaCompiler.MAGIC;
        timestamp = data.getLong(4);
        vertices = good(data.getInt(12), LankaCompiler.MAX_REFS);
        edges = good(data.getInt(16), LankaCompiler.MAX_REFS);
        int pointCount = good(data.getInt(20), LankaCompiler.MAX_REFS * 2);
        int ruleCount = good(data.getInt(24), LankaCompiler.MAX_RULES);
        int nameCount = good(data.getInt(28), LankaCompiler.MAX_LABELS);
        int placeCount = good(data.getInt(32), LankaCompiler.MAX_LABELS);
        if (vertices == 0 || edges == 0 || nameCount == 0) throw broken();
        edgeOffset = LankaCompiler.HEADER_BYTES + vertices * 8;
        shapeOffset = edgeOffset + edges * LankaCompiler.EDGE_BYTES;
        int ruleOffset = shapeOffset + pointCount * 8;
        int catalogOffset = ruleOffset + ruleCount * LankaCompiler.RULE_BYTES;
        if (catalogOffset + nameCount * 2 + placeCount * (enhancedIndex ? 25L : 21L) > data.limit()) throw broken();
        for (int i = 0, pos = ruleOffset; i < ruleCount; i++, pos += LankaCompiler.RULE_BYTES) {
            int via = data.getInt(pos);
            if (via < 0 || via >= vertices) throw broken();
            List<Rule> at = rules.get(via);
            if (at == null) { at = new ArrayList<>(1); rules.put(via, at); }
            at.add(new Rule(data.getLong(pos + 4), data.getLong(pos + 12), data.get(pos + 20)));
        }
        names = new String[nameCount]; keys = new String[nameCount]; places = new Place[placeCount];
        List<Place> towns = new ArrayList<>();
        ByteBuffer catalog = data.asReadOnlyBuffer(); catalog.position(catalogOffset);
        try (DataInputStream in = new DataInputStream(new InputStream() {
            @Override public int read() { return catalog.hasRemaining() ? catalog.get() & 255 : -1; }
            @Override public int read(byte[] to, int off, int len) {
                if (len == 0) return 0;
                if (!catalog.hasRemaining()) return -1;
                int count = Math.min(len, catalog.remaining()); catalog.get(to, off, count); return count;
            }
        })) {
            for (int i = 0; i < nameCount; i++) {
                if ((i & 4095) == 0) LankaCompiler.interrupted();
                names[i] = in.readUTF(); keys[i] = LankaSearch.labelKey(names[i]);
            }
            if (!names[0].isEmpty()) throw broken();
            for (int i = 0; i < places.length; i++) {
                if ((i & 4095) == 0) LankaCompiler.interrupted();
                Point point = new Point(in.readInt(), in.readInt());
                int name = in.readInt(), a = in.readInt(), b = in.readInt(), area = enhancedIndex ? in.readInt() : 0;
                if (name <= 0 || name >= names.length || a < 0 || a >= names.length || b < 0 || b >= names.length
                        || area < 0 || area >= names.length) throw broken();
                int rank = in.readUnsignedByte();
                if (rank > (enhancedIndex ? 6 : 5) || !point.covered()) throw broken();
                places[i] = new Place(point, names[name], names[area], rank, name, a, b, area);
                if (rank <= 3) towns.add(places[i]);
            }
            if (in.read() != -1) throw broken();
        }
        settlements = towns.toArray(new Place[0]);
        int[] degrees = new int[vertices], occupancy = new int[CELLS];
        int majorCount = 0;
        for (int e = 0; e < edges; e++) {
            if ((e & 8191) == 0) LankaCompiler.interrupted();
            int a = from(e), b = to(e), first = base(e), n = shapeCount(e);
            if (a < 0 || b < 0 || a >= vertices || b >= vertices || n < 2 || n > 128 || first < 0 || first > pointCount - n
                    || integer(e, 16) < 0 || integer(e, 16) >= names.length || category(e) > 6
                    || !(length(e) > 0 && length(e) < 500_000) || speed(e) < 1 || speed(e) > 85
                    || (flags(e) & (LankaCompiler.FORWARD | LankaCompiler.REVERSE)) == 0
                    || slotMaxX(e) - slotMinX(e) > 10 || slotMaxY(e) - slotMinY(e) > 10) throw broken();
            if (forward(e)) degrees[a]++;
            if (reverse(e)) degrees[b]++;
            if (category(e) <= 3) majorCount++;
            for (int y = slotMinY(e); y <= slotMaxY(e); y++) {
                for (int x = slotMinX(e); x <= slotMaxX(e); x++) occupancy[y * COLUMNS + x]++;
            }
        }
        junctions = starts(degrees); buckets = starts(occupancy);
        if (buckets[CELLS] > edges * 8L) throw broken();
        arcs = new int[junctions[vertices]];
        spatial = new int[buckets[CELLS]];
        major = new int[majorCount];
        int index = 0;
        for (int e = 0; e < edges; e++) {
            if ((e & 8191) == 0) LankaCompiler.interrupted();
            if (forward(e)) arcs[degrees[from(e)]++] = e << 1;
            if (reverse(e)) arcs[degrees[to(e)]++] = (e << 1) | 1;
            if (category(e) <= 3) major[index++] = e;
            for (int y = slotMinY(e); y <= slotMaxY(e); y++) {
                for (int x = slotMinX(e); x <= slotMaxX(e); x++) spatial[occupancy[y * COLUMNS + x]++] = e;
            }
        }
    }

    private static int good(int value, int max) throws IOException { if (value < 0 || value > max) throw broken(); return value; }
    private static IOException broken() { return new IOException("The saved Sri Lanka map could not be read. Install the map again."); }
    private static int[] starts(int[] counts) {
        int[] offsets = new int[counts.length + 1];
        for (int i = 0; i < counts.length; i++) { offsets[i + 1] = offsets[i] + counts[i]; counts[i] = offsets[i]; }
        return offsets;
    }

    public int edgeCount() { return edges; }
    private int field(int edge, int bytes) { return edgeOffset + edge * LankaCompiler.EDGE_BYTES + bytes; }
    private int integer(int edge, int bytes) { return data.getInt(field(edge, bytes)); }
    int from(int edge) { return integer(edge, 0); }
    int to(int edge) { return integer(edge, 4); }
    int end(int arc) { return (arc & 1) == 0 ? to(arc >>> 1) : from(arc >>> 1); }
    private int base(int edge) { return integer(edge, 8); }
    public int shapeCount(int edge) { return integer(edge, 12); }
    private String label(int edge) { return names[integer(edge, 16)]; }
    public String roadName(int edge) { return (flags(edge) & LankaCompiler.SIGNPOST) == 0 ? label(edge) : ""; }
    String signpost(int edge) { return (flags(edge) & LankaCompiler.SIGNPOST) != 0 ? label(edge) : ""; }
    private int flags(int edge) { return integer(edge, 20); }
    public int category(int edge) { return flags(edge) & 15; }
    boolean forward(int edge) { return (flags(edge) & LankaCompiler.FORWARD) != 0; }
    boolean reverse(int edge) { return (flags(edge) & LankaCompiler.REVERSE) != 0; }
    boolean roundabout(int edge) { return (flags(edge) & LankaCompiler.ROUNDABOUT) != 0; }
    boolean link(int edge) { return (flags(edge) & LankaCompiler.LINK) != 0; }
    int speed(int edge) { return (flags(edge) >>> 8) & 127; }
    float length(int edge) { return data.getFloat(field(edge, 24)); }
    long way(int edge) { return data.getLong(field(edge, 28)); }
    private boolean visible(int edge, int south, int west, int north, int east) {
        return integer(edge, 40) >= south && integer(edge, 36) <= north && integer(edge, 48) >= west && integer(edge, 44) <= east;
    }
    private int slotMinX(int e) { return cellX(integer(e, 44)); }
    private int slotMaxX(int e) { return cellX(integer(e, 48)); }
    private int slotMinY(int e) { return cellY(integer(e, 36)); }
    private int slotMaxY(int e) { return cellY(integer(e, 40)); }
    private static int cellX(int lon) { return Math.max(0, Math.min(COLUMNS - 1, (lon - LankaRegion.WEST) / CELL)); }
    private static int cellY(int lat) { return Math.max(0, Math.min(ROWS - 1, (lat - LankaRegion.SOUTH) / CELL)); }
    public int lat(int e, int p) { return data.getInt(shapeOffset + (base(e) + p) * 8); }
    public int lon(int e, int p) { return data.getInt(shapeOffset + (base(e) + p) * 8 + 4); }
    int nodeLat(int vertex) { return data.getInt(LankaCompiler.HEADER_BYTES + vertex * 8); }
    int nodeLon(int vertex) { return data.getInt(LankaCompiler.HEADER_BYTES + vertex * 8 + 4); }
    public Place[] settlements() { return settlements.clone(); }

    public void viewport(int south, int west, int north, int east, int maxClass, Edges found) {
        if (north < LankaRegion.SOUTH || west > LankaRegion.EAST || south > LankaRegion.NORTH || east < LankaRegion.WEST) return;
        if (maxClass <= 3) {
            for (int e : major) if (category(e) <= maxClass && visible(e, south, west, north, east)) found.include(e);
            return;
        }
        int x0 = cellX(west), y0 = cellY(south), x1 = cellX(east), y1 = cellY(north);
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            int cell = y * COLUMNS + x;
            for (int i = buckets[cell]; i < buckets[cell + 1]; i++) {
                int e = spatial[i];
                if (Math.max(x0, slotMinX(e)) == x && Math.max(y0, slotMinY(e)) == y
                        && category(e) <= maxClass && visible(e, south, west, north, east)) found.include(e);
            }
        }
    }

    enum SnapPurpose { START, DESTINATION_PIN, DESTINATION_PLACE }

    /** A moving, reliable bearing chooses a legal direction before the graph search starts. */
    Snap snap(Point point, float limitMeters, float bearing, SnapPurpose purpose) {
        if (point == null || !point.covered()) return null;
        int r = (int) (limitMeters * 10 + 1);
        boolean directed = LankaRegion.validBearing(bearing);
        Snap[] best = {null};
        viewport(point.lat - r, point.lon - r, point.lat + r, point.lon + r, 6, e -> {
            int y = lat(e, 0), x = lon(e, 0);
            float start = 0;
            int allowed = flags(e) & (LankaCompiler.FORWARD | LankaCompiler.REVERSE);
            boolean limitedAccess = category(e) == 0 && purpose != SnapPurpose.START;
            if (limitedAccess && purpose == SnapPurpose.DESTINATION_PLACE) return;
            for (int i = 1, n = shapeCount(e); i < n; i++) {
                int y2 = lat(e, i), x2 = lon(e, i);
                float length = LankaRegion.meters(y, x, y2, x2);
                if (length == 0) continue;
                double fraction = LankaRegion.fraction(point, y, x, y2, x2);
                int a = LankaRegion.interpolate(y, y2, fraction), b = LankaRegion.interpolate(x, x2, fraction);
                float gap = LankaRegion.meters(a, b, point.lat, point.lon);
                int mask = allowed;
                float mismatch = 0;
                if (directed && gap <= limitMeters) {
                    float heading = LankaRegion.bearing(y, x, y2, x2);
                    float f = LankaRegion.angle(heading, bearing), back = LankaRegion.angle((heading + 180) % 360, bearing);
                    if (f > 78) mask &= ~LankaCompiler.FORWARD;
                    if (back > 78) mask &= ~LankaCompiler.REVERSE;
                    mismatch = Math.min((mask & LankaCompiler.FORWARD) != 0 ? f : 180, (mask & LankaCompiler.REVERSE) != 0 ? back : 180);
                }
                // Don't send a driver to an expressway above or alongside their destination pin.
                // A pin intentionally placed on its geometry can still route there.
                if (gap <= limitMeters && mask != 0 && (!limitedAccess || gap <= 9)) {
                    float score = gap + mismatch * .30f + (limitedAccess ? gap <= 2 ? 5 : 50 : 0);
                    if (best[0] == null || score < best[0].score) {
                        best[0] = new Snap(e, new Point(a, b), start + (float) fraction * length, gap, mask, score);
                    }
                }
                start += length; y = y2; x = x2;
            }
        });
        return best[0];
    }

    /** Describe a fix using local data only. Do not substitute a snapped point or house number. */
    public Nearby nearby(Point point) {
        if (point == null || !point.covered()) return new Nearby("", "");
        Snap road = snap(point, 55, -1, SnapPurpose.START);
        float closest = 3_000;
        int radius = (int) Math.ceil(closest / (LankaRegion.METERS_PER_UNIT * LankaRegion.LONGITUDE_SCALE));
        String locality = "";
        for (int i = 0; i < settlements.length; i++) {
            if ((i & 255) == 0 && Thread.currentThread().isInterrupted()) break;
            Place place = settlements[i];
            if (Math.abs(place.point.lat - point.lat) > radius || Math.abs(place.point.lon - point.lon) > radius) continue;
            float meters = LankaRegion.meters(point, place.point);
            // Settlement labels are center points, not administrative boundaries.
            if (meters < closest && meters <= (place.rank <= 1 ? 3_000 : 1_500) && !place.title.trim().isEmpty()) {
                closest = meters;
                locality = place.title;
            }
        }
        return new Nearby(road == null ? "" : roadName(road.edge), locality);
    }

    /** Edge-based restrictions. In particular, a same-way no-U-turn is not a ban on continuing straight. */
    boolean turn(int node, int incoming, int outgoing) {
        if (rules.isEmpty() || incoming < 0) return true;
        List<Rule> at = rules.get(node);
        if (at == null) return true;
        long fromWay = way(incoming >>> 1), toWay = way(outgoing >>> 1);
        boolean only = false, compatible = false;
        for (Rule r : at) {
            if (r.from != fromWay) continue;
            if (r.kind == 1) { only = true; compatible |= r.to == toWay && (incoming ^ 1) != outgoing; }
            else if (r.to == toWay && (r.kind == 0 || r.from != r.to || (incoming ^ 1) == outgoing)) return false;
        }
        return !only || compatible;
    }

    public List<Place> search(String input, Point near) {
        return LankaSearch.find(input, near, places, settlements, keys);
    }
}
