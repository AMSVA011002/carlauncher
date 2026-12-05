package lk.vezel.console.nav;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.InflaterInputStream;

/** Streaming reader for the documented openstreetmap/OSM-binary schema. No whole-extract DOM. */
final class OsmPbf {
    private static final int MAX_BLOCK = 32 * 1024 * 1024;
    static final long MAX_FILE = 280L * 1024 * 1024;
    private static final Slice EMPTY = new Slice(new byte[0]);

    interface Visitor {
        default void node(long id, int lat, int lon, Tags tags) throws IOException {}
        default void way(long id, Slice refs, Tags tags) throws IOException {}
        default void relation(Slice roles, Slice refs, Slice types, Tags tags) throws IOException {}
        default void progress(long bytes, long total) throws IOException {}
    }

    private OsmPbf() {}

    static long read(File file, boolean nodes, Visitor visitor) throws IOException {
        long size = file.length(), offset = 0, stamp = 0;
        if (size <= 0 || size > MAX_FILE) throw invalid("wrong extract size");
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            while (offset < size) {
                visitor.progress(offset, size);
                int len = in.readInt();
                if (len <= 0 || len > 64 * 1024 || offset + 4L + len > size) throw invalid("bad block header");
                byte[] header = new byte[len]; in.readFully(header);
                Slice cursor = new Slice(header);
                String type = "";
                int bytes = 0;
                while (cursor.next()) {
                    if (cursor.is(1, 2)) type = cursor.slice().text();
                    else if (cursor.is(3, 0)) bytes = cursor.integer();
                    else cursor.skip();
                }
                long next = offset + 4L + len + bytes;
                if (bytes <= 0 || bytes > MAX_BLOCK || next > size) throw invalid("bad block size");
                byte[] payload = new byte[bytes]; in.readFully(payload);
                if (offset == 0) {
                    if (!"OSMHeader".equals(type)) throw invalid("not an OpenStreetMap PBF extract");
                    stamp = header(unpack(payload));
                } else if ("OSMData".equals(type)) {
                    block(unpack(payload), nodes, visitor);
                } else throw invalid("unsupported block " + type);
                offset = next;
            }
        }
        visitor.progress(size, size);
        return stamp;
    }

    private static Slice unpack(byte[] data) throws IOException {
        Slice fields = new Slice(data), raw = null, compressed = null;
        int size = 0;
        while (fields.next()) {
            if (fields.is(1, 2)) raw = fields.slice();
            else if (fields.is(2, 0)) size = fields.integer();
            else if (fields.is(3, 2)) compressed = fields.slice();
            else fields.skip();
        }
        if (raw != null && compressed == null && raw.available()) return raw;
        if (compressed == null || raw != null || size <= 0 || size > MAX_BLOCK) throw invalid("unsupported PBF compression");
        byte[] result = new byte[size];
        try (InputStream inflater = new InflaterInputStream(new ByteArrayInputStream(compressed.data, compressed.pos, compressed.remaining()))) {
            int i = 0;
            while (i < result.length) {
                int n = inflater.read(result, i, result.length - i);
                if (n < 0) throw invalid("truncated block");
                i += n;
            }
            if (inflater.read() != -1) throw invalid("oversized block");
        }
        return new Slice(result);
    }

    private static long header(Slice h) throws IOException {
        long timestamp = 0;
        boolean schema = false;
        while (h.next()) {
            if (h.is(1, 2)) {
                Slice b = h.slice();
                while (b.next()) {
                    if (b.wire == 0 && b.field >= 1 && b.field <= 4) {
                        int field = b.field;
                        long n = b.signed();
                        if ((field <= 2 && (n < LankaRegion.WEST * 1000L || n > LankaRegion.EAST * 1000L))
                                || (field >= 3 && (n < LankaRegion.SOUTH * 1000L || n > LankaRegion.NORTH * 1000L))) {
                            throw invalid("choose the Sri Lanka extract, not a regional or world file");
                        }
                    } else b.skip();
                }
            } else if (h.is(4, 2)) {
                String required = h.slice().text();
                if ("OsmSchema-V0.6".equals(required)) schema = true;
                else if (!"DenseNodes".equals(required) && !"LocationsOnWays".equals(required)) {
                    throw invalid("unsupported OSM feature " + required);
                }
            } else if (h.is(32, 0)) timestamp = h.varint();
            else h.skip();
        }
        if (!schema) throw invalid("missing OSM schema");
        return timestamp;
    }

    private static void block(Slice p, boolean nodes, Visitor visitor) throws IOException {
        Slice table = null, pass = p.copy();
        int gran = 100;
        long lat0 = 0, lon0 = 0;
        while (p.next()) {
            if (p.is(1, 2)) table = p.slice();
            else if (p.is(17, 0)) gran = p.integer();
            else if (p.is(19, 0)) lat0 = p.varint();
            else if (p.is(20, 0)) lon0 = p.varint();
            else p.skip();
        }
        if (table == null || gran < 1 || gran > 10_000 || lat0 < -90_000_000_000L || lat0 > 90_000_000_000L
                || lon0 < -180_000_000_000L || lon0 > 180_000_000_000L) throw invalid("invalid coordinate block");
        // Node blocks without any tagged nodes need no string decoding at all.
        Strings strings = new Strings(table);
        while (pass.next()) {
            if (!pass.is(2, 2)) { pass.skip(); continue; }
            Slice group = pass.slice();
            while (group.next()) {
                int type = group.field;
                if (group.wire != 2 || (nodes ? type != 1 && type != 2 : type != 3 && type != 4)) { group.skip(); continue; }
                Slice element = group.slice();
                if (type == 2) { dense(element, gran, lat0, lon0, strings, visitor); continue; }
                long id = 0, lat = 0, lon = 0;
                Slice keys = EMPTY, values = EMPTY, refs = EMPTY, roles = EMPTY, types = EMPTY;
                while (element.next()) {
                    if (element.is(1, 0)) id = type == 1 ? element.signed() : element.varint();
                    else if (element.is(2, 2)) keys = element.slice();
                    else if (element.is(3, 2)) values = element.slice();
                    else if (type == 1 && element.is(8, 0)) lat = element.signed();
                    else if (type == 1 && element.is(9, 0)) lon = element.signed();
                    else if (type == 3 && element.is(8, 2)) refs = element.slice();
                    else if (type == 4 && element.is(8, 2)) roles = element.slice();
                    else if (type == 4 && element.is(9, 2)) refs = element.slice();
                    else if (type == 4 && element.is(10, 2)) types = element.slice();
                    else element.skip();
                }
                if (id <= 0) throw invalid("invalid OSM element ID");
                Tags tags = keys.available() ? new Tags(strings, keys, values) : Tags.NONE;
                if (type == 1) visitor.node(id, coord(lat, gran, lat0), coord(lon, gran, lon0), tags);
                else if (type == 3) visitor.way(id, refs, tags);
                else visitor.relation(roles, refs, types, tags);
            }
        }
    }

    private static void dense(Slice d, int gran, long lat0, long lon0, Strings table, Visitor visitor) throws IOException {
        Slice ids = EMPTY, lats = EMPTY, lons = EMPTY, tags = EMPTY;
        while (d.next()) {
            if (d.is(1, 2)) ids = d.slice();
            else if (d.is(8, 2)) lats = d.slice();
            else if (d.is(9, 2)) lons = d.slice();
            else if (d.is(10, 2)) tags = d.slice();
            else d.skip();
        }
        long id = 0, lat = 0, lon = 0;
        boolean hasTags = tags.available();
        while (ids.available()) {
            id += ids.signed(); lat += lats.signed(); lon += lons.signed();
            if (id <= 0) throw invalid("invalid dense node ID");
            Tags t = Tags.NONE;
            if (hasTags) {
                int from = tags.pos;
                while (tags.integer() != 0) tags.integer();
                if (tags.pos > from + 1) t = new Tags(table, new Slice(tags.data, from, tags.pos - 1), null);
            }
            visitor.node(id, coord(lat, gran, lat0), coord(lon, gran, lon0), t);
        }
        if (lats.available() || lons.available() || tags.available()) throw invalid("mismatched dense nodes");
    }

    private static int coord(long value, int gran, long base) throws IOException {
        if (value < -360_000_000_000L || value > 360_000_000_000L) throw invalid("invalid coordinate");
        long nano = value * gran + base;
        if (nano < -180_000_000_000L || nano > 180_000_000_000L) throw invalid("invalid coordinate");
        return (int) Math.round(nano / 1000d);
    }

    static IOException invalid(String info) { return new IOException("Invalid Sri Lanka map: " + info + "."); }

    private static final class Strings {
        private Slice source;
        private String[] values;
        Strings(Slice source) { this.source = source; }
        String get(int index) throws IOException {
            if (values == null) {
                Slice counter = source.copy();
                int size = 0;
                while (counter.next()) { if (counter.is(1, 2)) size++; counter.skip(); }
                if (size > 250_000) throw invalid("too many strings in a block");
                values = new String[size];
                int i = 0;
                while (source.next()) {
                    if (source.is(1, 2)) values[i++] = source.slice().text();
                    else source.skip();
                }
                source = null;
            }
            if (index < 0 || index >= values.length) throw invalid("bad tag index");
            return values[index];
        }
    }

    static final class Tags {
        static final Tags NONE = new Tags(null, EMPTY, EMPTY);
        private final Strings strings;
        private final Slice keys, values;
        Tags(Strings strings, Slice keys, Slice values) { this.strings = strings; this.keys = keys; this.values = values; }
        String get(String key) throws IOException {
            if (!keys.available()) return "";
            Slice k = keys.copy(), v = values == null ? k : values.copy();
            while (k.available()) {
                int id = k.integer(), value = v.integer();
                if (key.equals(strings.get(id))) return strings.get(value);
            }
            return "";
        }
        String string(int id) throws IOException { return strings.get(id); }
    }

    static final class Slice {
        final byte[] data;
        final int end;
        int pos, field, wire;
        Slice(byte[] data) { this(data, 0, data.length); }
        Slice(byte[] data, int pos, int end) { this.data = data; this.pos = pos; this.end = end; }
        Slice copy() { return new Slice(data, pos, end); }
        boolean available() { return pos < end; }
        int remaining() { return end - pos; }
        boolean is(int f, int w) { return field == f && wire == w; }
        boolean next() throws IOException {
            if (!available()) return false;
            int tag = integer();
            field = tag >>> 3; wire = tag & 7;
            if (field == 0) throw invalid("invalid protobuf tag");
            return true;
        }
        long varint() throws IOException {
            long n = 0;
            for (int bits = 0; bits <= 63 && pos < end; bits += 7) {
                int b = data[pos++] & 255;
                if (bits == 63 && b > 1) break;
                n |= (long) (b & 127) << bits;
                if (b < 128) return n;
            }
            throw invalid("invalid protobuf integer");
        }
        long signed() throws IOException { long n = varint(); return (n >>> 1) ^ -(n & 1); }
        int integer() throws IOException {
            long n = varint();
            if (n < 0 || n > Integer.MAX_VALUE) throw invalid("invalid protobuf length or index");
            return (int) n;
        }
        Slice slice() throws IOException {
            int n = integer(), start = pos;
            advance(n);
            return new Slice(data, start, pos);
        }
        String text() { return new String(data, pos, remaining(), StandardCharsets.UTF_8); }
        void skip() throws IOException {
            switch (wire) {
                case 0: varint(); break;
                case 1: advance(8); break;
                case 2: advance(integer()); break;
                case 5: advance(4); break;
                default: throw invalid("unsupported protobuf field");
            }
        }
        private void advance(int n) throws IOException {
            if (n > remaining()) throw invalid("truncated protobuf field");
            pos += n;
        }
    }
}
