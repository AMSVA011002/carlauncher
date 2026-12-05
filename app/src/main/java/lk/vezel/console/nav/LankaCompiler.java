package lk.vezel.console.nav;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Creates a bounded, memory-mappable road pack from the single-country extract, off the UI thread. */
public final class LankaCompiler {
    static final int LEGACY_MAGIC = 0x564c4b01, MAGIC = 0x564c4b02;
    static final int EDGE_BYTES = 52, RULE_BYTES = 21, HEADER_BYTES = 40;
    static final int FORWARD = 16, REVERSE = 32, ROUNDABOUT = 64, LINK = 128, SIGNPOST = 1 << 15;
    static final int MAX_REFS = 5_000_000, MAX_WAYS = 650_000, MAX_LABELS = 220_000, MAX_RULES = 60_000;
    private static final int MAX_WAY_POINTS = 2_000, MAX_EDGE_POINTS = 128;
    private static final int MAX_AREA_REFS = 290_000, AREA_SAMPLES = 12;

    public interface Progress { void set(String stage, long done, long total) throws IOException; }

    private LankaCompiler() {}

    /** The caller owns the temporary directory and atomically installs the output after validation. */
    public static void compile(File pbf, File scratch, File output, Progress progress) throws IOException {
        ReadWays ways = new ReadWays(progress);
        File spool = new File(scratch, "roads.tmp"), areas = new File(scratch, "places.tmp");
        long stamp;
        try (DataOutputStream out = writer(spool); DataOutputStream places = writer(areas)) {
            ways.spool = out; ways.areas = places;
            stamp = OsmPbf.read(pbf, false, ways);
        }
        if (ways.count == 0) throw OsmPbf.invalid("no public driving roads");
        ways.refs.sort(); ways.areaNodes.sort();
        Coordinates points = new Coordinates(ways, new File(scratch, "coordinates.tmp"));
        OsmPbf.read(pbf, true, points);
        areaPlaces(areas, points);
        List<Rule> rules = ways.rules;
        for (Rule rule : rules) {
            rule.node = ways.refs.find(rule.via);
            if (rule.node >= 0) ways.refs.junctions.set(rule.node);
        }
        File vertices = new File(scratch, "vertices.tmp"), edges = new File(scratch, "edges.tmp"), shape = new File(scratch, "shape.tmp");
        Graph graph = new Graph(points);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(spool)));
             DataOutputStream vertexOut = writer(vertices); DataOutputStream edgeOut = writer(edges); DataOutputStream shapeOut = writer(shape)) {
            int[] refs = new int[MAX_WAY_POINTS];
            for (int i = 0; i < ways.count; i++) {
                if ((i & 4095) == 0) progress.set("Building the road network", i, ways.count);
                long way = in.readLong();
                int code = in.readInt(), label = in.readInt(), alias = in.readInt(), other = in.readInt(), n = in.readInt();
                for (int j = 0; j < n; j++) refs[j] = ways.refs.find(in.readLong());
                if (ways.viaWays.contains(way)) continue;
                int begin = -1;
                Label street = label == 0 || (code & SIGNPOST) != 0 ? null : new Label(label, alias, other, 0, 5);
                for (int j = 0; j < n; j++) {
                    int index = refs[j];
                    if (index < 0 || points.lat(index) == 0 || points.barriers.get(index)) { begin = -1; continue; }
                    if (begin >= 0 && meters(points, refs[j - 1], index) > 15_000) begin = -1;
                    if (begin < 0) { begin = j; continue; }
                    if (j < n - 1 && !ways.refs.junctions.get(index) && j - begin + 1 < MAX_EDGE_POINTS
                            && meters(points, refs[begin], index) < 1_600
                            && refs[j + 1] >= 0 && points.lat(refs[j + 1]) != 0 && !points.barriers.get(refs[j + 1])) continue;
                    if (graph.edge(refs, begin, j, way, code, label, vertexOut, edgeOut, shapeOut) && street != null) {
                        int mid = (begin + j) / 2, a = refs[mid], b = refs[(begin + j + 1) / 2];
                        int y = (points.lat(a) + points.lat(b)) / 2, x = (points.lon(a) + points.lon(b)) / 2;
                        if (LankaRegion.contains(y, x)) ways.catalog.place(y, x, street);
                    }
                    begin = j;
                }
            }
        }
        if (graph.edges == 0) throw OsmPbf.invalid("no connected roads inside Sri Lanka");
        int count = 0;
        for (Rule rule : rules) {
            rule.node = rule.node < 0 ? -1 : points.vertex(rule.node) - 1;
            if (rule.node >= 0) count++;
        }
        progress.set("Saving the Sri Lanka map", 0, 0);
        try (DataOutputStream out = writer(output)) {
            out.writeInt(MAGIC); out.writeLong(stamp);
            out.writeInt(graph.vertices); out.writeInt(graph.edges); out.writeInt(graph.shapes);
            out.writeInt(count); out.writeInt(ways.catalog.names.size()); out.writeInt(ways.catalog.places.size());
            out.writeInt(0); // reserved
            copy(vertices, out); copy(edges, out); copy(shape, out);
            for (Rule rule : rules) {
                if (rule.node < 0) continue;
                out.writeInt(rule.node); out.writeLong(rule.from); out.writeLong(rule.to); out.writeByte(rule.kind);
            }
            for (String s : ways.catalog.names) out.writeUTF(s);
            for (Place place : ways.catalog.places) {
                out.writeInt(place.y); out.writeInt(place.x); place.label.write(out);
            }
        }
    }

    private static void areaPlaces(File areas, Coordinates points) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(areas)))) {
            for (int i = 0; i < points.ways.areaCount; i++) {
                if ((i & 4095) == 0) interrupted();
                Label label = new Label(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readUnsignedByte());
                int n = in.readUnsignedByte();
                long lat = 0, lon = 0;
                int good = 0;
                for (int j = 0; j < n; j++) {
                    int index = points.ways.areaNodes.find(in.readLong());
                    if (index < 0 || points.areaLat(index) == 0) continue;
                    lat += points.areaLat(index); lon += points.areaLon(index); good++;
                }
                // Only use a representative area pin when all the sampled vertices are present in LK.
                if (n > 0 && good == n && LankaRegion.contains((int) (lat / n), (int) (lon / n))) {
                    points.ways.catalog.place((int) (lat / n), (int) (lon / n), label);
                }
            }
        }
    }

    private static DataOutputStream writer(File file) throws IOException {
        return new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 64 * 1024));
    }

    private static void copy(File from, DataOutputStream out) throws IOException {
        byte[] b = new byte[64 * 1024];
        try (FileInputStream in = new FileInputStream(from)) {
            for (int n; (n = in.read(b)) != -1;) {
                interrupted(); out.write(b, 0, n);
            }
        }
    }

    static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Map operation cancelled.");
    }

    private static float meters(Coordinates p, int a, int b) { return LankaRegion.meters(p.lat(a), p.lon(a), p.lat(b), p.lon(b)); }

    private static final class RefIndex {
        long[] ids = new long[65_536];
        int count;
        final BitSet junctions = new BitSet();
        void add(long id) throws IOException {
            if (id <= 0 || count >= MAX_REFS) throw OsmPbf.invalid("too many road references");
            if (count == ids.length) ids = Arrays.copyOf(ids, Math.min(MAX_REFS, ids.length + ids.length / 2));
            ids[count++] = id;
        }
        void sort() {
            Arrays.sort(ids, 0, count);
            int index = 0;
            for (int i = 0; i < count;) {
                long id = ids[i];
                int next = i + 1;
                while (next < count && ids[next] == id) next++;
                if (next > i + 1) junctions.set(index);
                ids[index++] = id;
                i = next;
            }
            count = index;
        }
        int find(long id) { return Arrays.binarySearch(ids, 0, count, id); }
    }

    private static final class Rule {
        final long via, from, to;
        final int kind;
        int node;
        Rule(long via, long from, long to, int kind) { this.via = via; this.from = from; this.to = to; this.kind = kind; }
    }

    private static final class Label {
        final int name, alias1, alias2, locality, rank;
        Label(int name, int a, int b, int locality, int rank) {
            this.name = name; alias1 = a; alias2 = b; this.locality = locality; this.rank = rank;
        }
        void write(DataOutputStream out) throws IOException {
            out.writeInt(name); out.writeInt(alias1); out.writeInt(alias2); out.writeInt(locality); out.writeByte(rank);
        }
    }

    private static final class Place {
        final int y, x;
        final Label label;
        Place(int y, int x, Label label) { this.y = y; this.x = x; this.label = label; }
    }

    private static final class Catalog {
        final List<String> names = new ArrayList<>();
        final List<Place> places = new ArrayList<>();
        final Map<String, Integer> lexicon = new HashMap<>();
        final Set<Long> streetAreas = new HashSet<>();
        Catalog() { names.add(""); }
        int name(String name) {
            if (name.isEmpty() || name.length() > 160) return 0;
            Integer known = lexicon.get(name);
            if (known != null) return known;
            if (names.size() >= MAX_LABELS) return 0;
            int id = names.size(); names.add(name); lexicon.put(name, id);
            return id;
        }
        void place(int y, int x, Label label) {
            if (label == null || label.name == 0 || places.size() >= MAX_LABELS) return;
            if (label.rank == 5 && !streetAreas.add(((long) label.name << 20) + (y - LankaRegion.SOUTH) / 20_000 * 256L + (x - LankaRegion.WEST) / 20_000)) return;
            places.add(new Place(y, x, label));
        }

        Label describe(OsmPbf.Tags tags, boolean area) throws IOException {
            String place = tags.get("place"), primary, street = first(tags.get("addr:street"), tags.get("addr:place"));
            String number = tags.get("addr:housenumber").trim();
            String address = street.isEmpty() || number.isEmpty() ? "" : number + " " + street;
            int rank;
            switch (place) {
                case "city": rank = 0; break;
                case "town": rank = 1; break;
                case "village": case "suburb": rank = 2; break;
                case "hamlet": case "neighbourhood": case "locality": rank = 3; break;
                default: rank = importantPlace(tags) ? 4 : 6;
            }
            if ((area && rank <= 3) || (rank == 6 && address.isEmpty())) return null;
            String local = tags.get("name"), si = tags.get("name:si"), ta = tags.get("name:ta");
            primary = rank == 6 ? address : first(tags.get("name:en"), local, si, ta, address);
            if (primary.isEmpty()) return null;
            String locality = joinDistinct(tags.get("addr:suburb"), tags.get("addr:city"), tags.get("addr:postcode"));
            return new Label(name(primary), name(joinDistinct(local, si, ta)), name(joinDistinct(tags.get("alt_name"), address)), name(locality), rank);
        }
    }

    private static String joinDistinct(String... values) {
        StringBuilder joined = new StringBuilder();
        List<String> used = new ArrayList<>(values.length);
        for (String value : values) {
            String clean = value.trim();
            if (clean.isEmpty() || used.contains(clean)) continue;
            if (joined.length() + clean.length() + (joined.length() == 0 ? 0 : 3) > 160) continue;
            if (joined.length() > 0) joined.append(" · ");
            joined.append(clean); used.add(clean);
        }
        return joined.toString();
    }

    private static boolean importantPlace(OsmPbf.Tags t) throws IOException {
        switch (t.get("amenity")) {
            case "hospital": case "clinic": case "fuel": case "charging_station": case "bus_station":
            case "school": case "university": case "college": case "pharmacy": case "police":
            case "post_office": case "bank": case "restaurant": case "place_of_worship": case "fire_station":
            case "marketplace": case "parking": return true;
            default: break;
        }
        switch (t.get("shop")) {
            case "supermarket": case "mall": case "department_store": return true;
            default: break;
        }
        String railway = t.get("railway");
        return "station".equals(railway) || "halt".equals(railway) || "aerodrome".equals(t.get("aeroway"))
                || "station".equals(t.get("public_transport")) || "bus_stop".equals(t.get("highway"))
                || !t.get("tourism").isEmpty() || "park".equals(t.get("leisure")) || "government".equals(t.get("office"));
    }

    private static final class ReadWays implements OsmPbf.Visitor {
        final RefIndex refs = new RefIndex(), areaNodes = new RefIndex();
        final Catalog catalog = new Catalog();
        final List<Rule> rules = new ArrayList<>();
        final Set<Long> viaWays = new HashSet<>();
        final Progress progress;
        DataOutputStream spool, areas;
        int count, areaCount, areaRefs;
        ReadWays(Progress progress) { this.progress = progress; }
        @Override public void progress(long bytes, long total) throws IOException {
            interrupted(); progress.set("Reading OpenStreetMap roads", bytes, total);
        }
        @Override public void way(long id, OsmPbf.Slice refs, OsmPbf.Tags t) throws IOException {
            if (t == OsmPbf.Tags.NONE || !refs.available()) return;
            String highway = t.get("highway");
            int type = roadClass(highway);
            if (type < 0 || "yes".equals(t.get("area"))) { area(refs, t); return; }
            if (excluded(t)) return;
            String direction = first(t.get("oneway:motorcar"), t.get("oneway:motor_vehicle"), t.get("oneway:vehicle"), t.get("oneway"));
            boolean roundabout = "roundabout".equals(t.get("junction"));
            boolean link = highway.endsWith("_link");
            int flags = type | (roundabout ? ROUNDABOUT : 0) | (link ? LINK : 0);
            if ("-1".equals(direction) || "reverse".equals(direction)) flags |= REVERSE;
            else if ("yes".equals(direction) || "true".equals(direction) || "1".equals(direction)
                    || (direction.isEmpty() && (roundabout || "motorway".equals(highway)))) flags |= FORWARD;
            else if (direction.isEmpty() || "no".equals(direction) || "false".equals(direction) || "0".equals(direction)) flags |= FORWARD | REVERSE;
            else return; // Reversible/alternating or otherwise unknown direction; no schedule is available.
            String conditional = first(t.get("oneway:conditional"), t.get("oneway:motorcar:conditional"), t.get("oneway:motor_vehicle:conditional"));
            if (!conditional.isEmpty()) return;
            int speed = speed(first(t.get("maxspeed:motorcar"), t.get("maxspeed")), type);
            flags |= (link ? Math.min(speed, 45) : speed) << 8;
            String refName = t.get("ref"), si = t.get("name:si"), ta = t.get("name:ta"), local = t.get("name");
            String name = first(t.get("name:en"), local, si, ta, refName);
            if (link && name.isEmpty()) {
                name = first(t.get("destination:en"), t.get("destination"), t.get("destination:ref"));
                if (!name.isEmpty()) flags |= SIGNPOST;
            }
            int n = 0;
            OsmPbf.Slice copy = refs.copy();
            while (copy.available()) { copy.varint(); n++; }
            if (n < 2) return;
            if (n > MAX_WAY_POINTS || count >= MAX_WAYS) throw OsmPbf.invalid("too many road ways or nodes");
            count++;
            spool.writeLong(id); spool.writeInt(flags); spool.writeInt(catalog.name(name));
            spool.writeInt(catalog.name(joinDistinct(local, si, ta))); spool.writeInt(catalog.name(joinDistinct(t.get("alt_name"), refName))); spool.writeInt(n);
            long ref = 0;
            while (refs.available()) {
                ref += refs.signed();
                this.refs.add(ref); spool.writeLong(ref);
            }
        }
        private void area(OsmPbf.Slice refs, OsmPbf.Tags t) throws IOException {
            if (areaRefs + AREA_SAMPLES > MAX_AREA_REFS || "no".equals(t.get("area"))) return;
            Label label = catalog.describe(t, true);
            if (label == null || label.name == 0) return;
            int n = 1;
            OsmPbf.Slice count = refs.copy();
            long first = count.signed(), last = first;
            while (count.available() && n <= MAX_WAY_POINTS) { last += count.signed(); n++; }
            if (n < 4 || n > MAX_WAY_POINTS || first <= 0 || last != first) return;
            // Sample a closed outline to create a representative pin, not an entrance.
            int samples = Math.min(n - 1, AREA_SAMPLES);
            label.write(areas); areas.writeByte(samples);
            long id = 0;
            for (int i = 0, next = 0; i < n && next < samples; i++) {
                id += refs.signed();
                if (i == next * (n - 1) / samples) {
                    areaNodes.add(id); areas.writeLong(id); next++;
                }
            }
            areaCount++; areaRefs += samples;
        }

        @Override public void relation(OsmPbf.Slice roles, OsmPbf.Slice refs, OsmPbf.Slice types, OsmPbf.Tags t) throws IOException {
            String type = t.get("type");
            if (!("restriction".equals(type) || "restriction:motorcar".equals(type)
                    || "restriction:motor_vehicle".equals(type) || "restriction:vehicle".equals(type))) return;
            for (String except : t.get("except").split("[;,]")) {
                if ("motorcar".equals(except.trim()) || "motor_vehicle".equals(except.trim()) || "vehicle".equals(except.trim())) return;
            }
            String rule = first(t.get("restriction:motorcar"), t.get("restriction:motor_vehicle"), t.get("restriction:vehicle"),
                    t.get("restriction"), t.get("restriction:motorcar:conditional"), t.get("restriction:motor_vehicle:conditional"), t.get("restriction:conditional"));
            int kind = rule.startsWith("only_") ? 1 : rule.startsWith("no_u_turn") ? 2 : rule.startsWith("no_") ? 0 : -1;
            if (kind < 0 || !roles.available()) return;
            List<Long> from = new ArrayList<>(1), to = new ArrayList<>(1);
            long via = 0, ref = 0;
            boolean viaWay = false;
            while (roles.available()) {
                String name = t.string(roles.integer());
                ref += refs.signed();
                int kindOfElement = types.integer();
                if ("via".equals(name)) {
                    if (kindOfElement == 0) via = ref;
                    else if (kindOfElement == 1) {
                        if (viaWays.size() >= MAX_RULES) throw OsmPbf.invalid("too many via-way restrictions");
                        viaWays.add(ref); viaWay = true;
                    }
                } else if (kindOfElement == 1 && "from".equals(name)) from.add(ref);
                else if (kindOfElement == 1 && "to".equals(name)) to.add(ref);
                if (from.size() + to.size() > 128) throw OsmPbf.invalid("oversized restriction");
            }
            // Conservatively exclude the via road of a via-way restriction instead of routing
            // an unsupported manoeuvre. Ordinary via-node restrictions preserve the other turns.
            if (viaWay || via <= 0) return;
            for (long a : from) for (long b : to) {
                if (rules.size() >= MAX_RULES) throw OsmPbf.invalid("too many turn restrictions");
                rules.add(new Rule(via, a, b, kind));
            }
        }
    }

    private static final class Coordinates implements OsmPbf.Visitor {
        final ReadWays ways;
        // Keep the dense coordinate table out of the Java heap on older 32-bit head units.
        final ByteBuffer points;
        final int areaOffset;
        final BitSet barriers = new BitSet();
        Coordinates(ReadWays ways, File path) throws IOException {
            this.ways = ways;
            areaOffset = ways.refs.count * 12;
            try (RandomAccessFile scratch = new RandomAccessFile(path, "rw")) {
                long bytes = areaOffset + ways.areaNodes.count * 8L;
                scratch.setLength(0); scratch.setLength(bytes);
                points = scratch.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, bytes);
            }
        }
        int lat(int i) { return points.getInt(i * 12); }
        int lon(int i) { return points.getInt(i * 12 + 4); }
        int areaLat(int i) { return points.getInt(areaOffset + i * 8); }
        int areaLon(int i) { return points.getInt(areaOffset + i * 8 + 4); }
        int vertex(int i) { return points.getInt(i * 12 + 8); }
        void vertex(int i, int value) { points.putInt(i * 12 + 8, value); }
        @Override public void progress(long bytes, long total) throws IOException {
            interrupted(); ways.progress.set("Indexing coordinates and places", bytes, total);
        }
        @Override public void node(long id, int y, int x, OsmPbf.Tags t) throws IOException {
            int index = ways.refs.find(id);
            int area = ways.areaNodes.count == 0 ? -1 : ways.areaNodes.find(id);
            if (index < 0 && area < 0 && t == OsmPbf.Tags.NONE) return;
            if (!LankaRegion.contains(y, x)) return;
            if (area >= 0) {
                points.putInt(areaOffset + area * 8, y); points.putInt(areaOffset + area * 8 + 4, x);
            }
            if (index >= 0) {
                points.putInt(index * 12, y); points.putInt(index * 12 + 4, x);
                if (t != OsmPbf.Tags.NONE && barrier(t)) barriers.set(index);
            }
            if (t != OsmPbf.Tags.NONE) ways.catalog.place(y, x, ways.catalog.describe(t, false));
        }
    }

    private static final class Graph {
        final Coordinates p;
        int vertices, edges, shapes;
        Graph(Coordinates p) { this.p = p; }
        int vertex(int index, DataOutputStream out) throws IOException {
            int indexOnMap = p.vertex(index);
            if (indexOnMap == 0) {
                out.writeInt(p.lat(index)); out.writeInt(p.lon(index));
                indexOnMap = ++vertices; p.vertex(index, indexOnMap);
            }
            return indexOnMap - 1;
        }
        boolean edge(int[] refs, int begin, int end, long way, int code, int label,
                     DataOutputStream vertices, DataOutputStream edges, DataOutputStream shape) throws IOException {
            float length = 0;
            int minY = Integer.MAX_VALUE, maxY = 0, minX = Integer.MAX_VALUE, maxX = 0;
            for (int i = begin; i <= end; i++) {
                int k = refs[i];
                minY = Math.min(minY, p.lat(k)); maxY = Math.max(maxY, p.lat(k));
                minX = Math.min(minX, p.lon(k)); maxX = Math.max(maxX, p.lon(k));
                if (i > begin) length += meters(p, refs[i - 1], k);
            }
            if (length <= 0) return false;
            edges.writeInt(vertex(refs[begin], vertices)); edges.writeInt(vertex(refs[end], vertices));
            edges.writeInt(shapes); edges.writeInt(end - begin + 1); edges.writeInt(label);
            edges.writeInt(code); edges.writeFloat(length); edges.writeLong(way);
            edges.writeInt(minY); edges.writeInt(maxY); edges.writeInt(minX); edges.writeInt(maxX);
            for (int i = begin; i <= end; i++) {
                shape.writeInt(p.lat(refs[i])); shape.writeInt(p.lon(refs[i]));
            }
            this.edges++; shapes += end - begin + 1;
            return true;
        }
    }

    private static int roadClass(String highway) {
        switch (highway) {
            case "motorway": case "motorway_link": return 0;
            case "trunk": case "trunk_link": return 1;
            case "primary": case "primary_link": return 2;
            case "secondary": case "secondary_link": return 3;
            case "tertiary": case "tertiary_link": return 4;
            case "residential": case "unclassified": case "living_street": return 5;
            case "service": return 6;
            default: return -1;
        }
    }
    private static int speed(String tag, int road) {
        int assumed;
        switch (road) {
            case 0: assumed = 85; break;
            case 1: assumed = 65; break;
            case 2: assumed = 55; break;
            case 3: assumed = 45; break;
            case 4: assumed = 38; break;
            case 5: assumed = 28; break;
            default: assumed = 14;
        }
        try {
            boolean mph = tag.endsWith(" mph");
            int value = (int) (Integer.parseInt(mph ? tag.substring(0, tag.length() - 4) : tag.trim()) * (mph ? 1.609344 : 1));
            return value > 0 ? Math.min(value, assumed) : assumed;
        } catch (NumberFormatException ignored) { return assumed; }
    }
    private static boolean excluded(OsmPbf.Tags t) throws IOException {
        String restriction = first(t.get("motorcar"), t.get("motor_vehicle"), t.get("vehicle"), t.get("access"));
        if (!publicAccess(restriction)) return true;
        return !first(t.get("motorcar:conditional"), t.get("motor_vehicle:conditional"), t.get("vehicle:conditional"), t.get("access:conditional")).isEmpty();
    }
    private static boolean publicAccess(String value) {
        return value.isEmpty() || "yes".equals(value) || "permissive".equals(value) || "designated".equals(value);
    }
    private static boolean barrier(OsmPbf.Tags t) throws IOException {
        String kind = t.get("barrier");
        if (kind.isEmpty()) return false;
        String access = first(t.get("motorcar"), t.get("motor_vehicle"), t.get("vehicle"), t.get("access"));
        if (!access.isEmpty()) return !publicAccess(access);
        return !("toll_booth".equals(kind) || "cattle_grid".equals(kind) || "border_control".equals(kind) || "entrance".equals(kind));
    }
    private static String first(String... tags) {
        for (String s : tags) if (!s.trim().isEmpty()) return s.trim();
        return "";
    }
}
