"""Generate tiny synthetic OSM-binary fixtures. None of these roads are used in the real map."""
import pathlib
import struct
import sys
import zlib


def varint(n):
    chunks = bytearray()
    while n > 127:
        chunks.append((n & 127) | 128)
        n >>= 7
    chunks.append(n)
    return chunks


def zig(n):
    return 2 * n if n >= 0 else -2 * n - 1


def num(k, n):
    return varint(k * 8) + varint(n)


def field(k, b):
    return varint(k * 8 + 2) + varint(len(b)) + b


def vec(k, xs):
    return field(k, b''.join(varint(x) for x in xs))


def delta(xs):
    last = 0
    for n in xs:
        yield zig(n - last)
        last = n


def blob(kind, body, zipped=False):
    body = num(2, len(body)) + field(3, zlib.compress(body)) if zipped else field(1, body)
    h = field(1, kind.encode()) + num(3, len(body))
    return struct.pack('>I', len(h)) + h + body


def make(out):
    strings = ['']

    def sid(s):
        if s not in strings:
            strings.append(s)
        return strings.index(s)

    def tags(t):
        return vec(2, map(sid, t)) + vec(3, map(sid, t.values()))

    nodes = {
        1: (6900000, 79900000), 2: (6900000, 79910000), 3: (6910000, 79910000),
        4: (6900000, 79920000), 5: (6910000, 79920000),
        11: (7050000, 80100000), 12: (7051000, 80103000), 13: (7050000, 80110000),
        21: (7100000, 80200000), 22: (7100000, 80210000),
        31: (7150000, 80300000), 32: (7150000, 80302000), 33: (7150000, 80304000),
        34: (7150000, 80306000), 35: (7150000, 80308000),
        51: (7200000, 80400000), 52: (7200000, 80410000),
        71: (9400000, 79250000), 72: (9400000, 79260000),  # outside the LK polygon, inside the rectangle
        75: (6901400, 79903100), 76: (6901600, 79903600),
        78: (7300100, 80450000), 79: (6900450, 79908100), 80: (6900650, 79908100),
        81: (6900650, 79908500), 82: (6900450, 79908500), 83: (6900540, 79908310),
        84: (6900350, 79918000), 85: (6900500, 79918000), 86: (6900460, 79918200),
        # Parallel roads: eastbound, westbound, then a separate eastbound frontage road.
        101: (7320000, 80300000), 102: (7320000, 80306000), 103: (7320110, 80300000), 104: (7320110, 80306000),
        105: (7320155, 80302000), 106: (7320155, 80306000),
        # A clockwise roundabout, with one ambiguous double exit on the south side.
        201: (7350000, 80396000), 202: (7350000, 80399750), 203: (7350250, 80400000),
        204: (7350000, 80400250), 205: (7349750, 80400000),
        206: (7354000, 80400000), 207: (7350000, 80404000), 208: (7346600, 80399600), 209: (7346620, 80400600),
        # Motorway and a separately connected street, plus a shallow fork.
        301: (7380000, 80500000), 302: (7380000, 80504000), 303: (7380000, 80512000),
        304: (7379600, 80504800), 305: (7379600, 80512000), 306: (7379990, 80508000),
        311: (7400000, 80496000), 312: (7400000, 80500000), 313: (7400000, 80504500), 314: (7398450, 80503500),
        # Slow but short one-way street and a longer, quicker bypass.
        401: (7550000, 80595000), 402: (7550000, 80600000), 403: (7550000, 80610000), 404: (7550000, 80615000),
        405: (7552200, 80600000), 406: (7552200, 80610000),
    }
    node_tags = {1: {'place': 'town', 'name:en': 'Lake Junction', 'name:si': 'වැව', 'name:ta': 'குளம்'},
                 3: {'amenity': 'hospital', 'name': 'Test Hospital', 'addr:city': 'Lake Junction'}, 33: {'barrier': 'bollard'},
                 71: {'place': 'city', 'name': 'Not Sri Lanka'},
                 75: {'addr:housenumber': '42/1', 'addr:street': 'Lake Road', 'addr:city': 'Lake Junction', 'addr:postcode': '10300'},
                 76: {'addr:housenumber': '42', 'addr:street': 'Lake Road', 'addr:city': 'Lake Junction'},
                 78: {'amenity': 'hospital', 'name': 'Test Hospital', 'addr:city': 'Hill Town'},
                 83: {'amenity': 'school', 'name': 'Closed School', 'addr:city': 'Lake Junction'},
                 306: {'tourism': 'hotel', 'name': 'Harbour Inn'}}
    dense = (vec(1, delta(nodes)) + vec(8, delta(y * 10 for y, _ in nodes.values()))
             + vec(9, delta(x * 10 for _, x in nodes.values()))
             + vec(10, [a for i in nodes for a in ([sid(s) for pair in node_tags.get(i, {}).items() for s in pair] + [0])]))
    # Also exercise non-dense node records.
    spare = num(1, zig(999)) + num(8, zig(6920000 * 10)) + num(9, zig(79900000 * 10)) + tags({'place': 'village', 'name': 'Sparse Village'})
    roads = [
        (101, [1, 2], {'highway': 'primary', 'name': 'Lake Road', 'name:si': 'වැව පාර', 'name:ta': 'ஏரி சாலை', 'ref': 'B123'}),
        (102, [2, 3], {'highway': 'residential', 'name': 'Narrow Road'}),
        (103, [2, 4, 5, 3], {'highway': 'secondary', 'name': 'Park Road'}),
        (104, [1, 3], {'highway': 'primary', 'access': 'private', 'name': 'Private Cut'}),
        (111, [11, 12, 13], {'highway': 'primary', 'oneway': 'yes', 'name': 'One Way Curve'}),
        (112, [21, 22], {'highway': 'secondary', 'oneway': '-1', 'name': 'Reverse One Way'}),
        (113, [31, 32, 33, 34, 35], {'highway': 'residential', 'name': 'Barrier Road'}),
        (114, [51, 52], {'highway': 'footway', 'name': 'Walk Only'}),
        (115, [71, 72], {'highway': 'primary', 'name': 'Overseas Road'}),
        (211, [79, 80, 81, 82, 79], {'amenity': 'school', 'name:en': 'Closed School', 'name:si': 'වැව විදුහල',
                                    'name:ta': 'ஏரி பள்ளி', 'alt_name': 'Lake School;Junior Classes',
                                    'addr:suburb': 'Moor Quarter', 'addr:city': 'Lake Junction', 'addr:postcode': '10300'}),
        (212, [84, 85, 86, 84], {'building': 'yes', 'addr:housenumber': '8/3', 'addr:street': 'Park Road', 'addr:city': 'Lake Junction'}),
        (213, [1, 2, 3, 1], {'amenity': 'parking', 'name': 'Polygon Car Park'}),
        (214, [71, 72, 79, 71], {'amenity': 'school', 'name': 'Outside Polygon'}),
        (215, [79, 80, 81], {'amenity': 'school', 'name': 'Open Way School'}),
        (301, [101, 102], {'highway': 'primary', 'name': 'East Avenue', 'oneway': 'yes'}),
        (302, [103, 104], {'highway': 'primary', 'name': 'West Avenue', 'oneway': '-1'}),
        (303, [105, 106], {'highway': 'residential', 'name': 'Frontage Road', 'oneway': 'yes'}),
        (304, [102, 104, 106], {'highway': 'residential'}),
        (305, [103, 101], {'highway': 'residential'}),
        (401, [201, 202], {'highway': 'secondary', 'name': 'Approach Road'}),
        (402, [202, 203, 204, 205, 202], {'highway': 'secondary', 'junction': 'roundabout'}),
        (403, [203, 206], {'highway': 'secondary', 'name': 'First Exit Road'}),
        (404, [204, 207], {'highway': 'secondary', 'name': 'Second Exit Road'}),
        (405, [205, 208], {'highway': 'residential', 'name': 'South Road'}),
        (406, [205, 209], {'highway': 'residential', 'name': 'Other South Road'}),
        (501, [301, 302, 303], {'highway': 'motorway', 'ref': 'E99'}),
        (502, [302, 304], {'highway': 'motorway_link', 'oneway': 'yes', 'destination:en': 'Harbour'}),
        (503, [304, 305], {'highway': 'secondary', 'name': 'Surface Street'}),
        (511, [311, 312, 313], {'highway': 'primary', 'name': 'Main Road'}),
        (512, [312, 314], {'highway': 'secondary', 'name': 'Branch Road'}),
        (601, [401, 402], {'highway': 'residential', 'name': 'West Approach'}),
        (602, [402, 403], {'highway': 'residential', 'maxspeed': '12', 'oneway': 'yes', 'name': 'Village Road'}),
        (603, [403, 404], {'highway': 'residential', 'name': 'East Approach'}),
        (604, [402, 405, 406, 403], {'highway': 'primary', 'name': 'High Road Bypass'}),
    ]
    encoded = b''.join(field(3, num(1, i) + tags(t) + vec(8, delta(ns))) for i, ns, t in roads)
    # From Lake Road no left onto Narrow Road. The alternate route must go around the block.
    relation = (num(1, 201) + tags({'type': 'restriction', 'restriction': 'no_left_turn'})
                + vec(8, map(sid, ['from', 'via', 'to'])) + vec(9, delta([101, 2, 102])) + vec(10, [1, 0, 1]))
    table = field(1, b''.join(field(1, s.encode('utf-8')) for s in strings))
    payload = blob('OSMData', table + field(2, field(1, spare) + field(2, dense))
                   + field(2, encoded + field(4, relation)), zipped=True)
    header = field(4, b'OsmSchema-V0.6') + field(4, b'DenseNodes') + num(32, 1_798_900_000)
    valid = blob('OSMHeader', header) + payload
    (out / 'sri-lanka.osm.pbf').write_bytes(valid)
    (out / 'truncated.osm.pbf').write_bytes(valid[:-3])
    (out / 'world.osm.pbf').write_bytes(blob('OSMHeader', header + field(1, num(1, zig(-30_000_000_000)))) + payload)

    # The 1.7.0/1.7.1 pack layout: no locality column, no new road flags.
    vertices = struct.pack('>iiii', 6900000, 79900000, 6900000, 79901000)
    edge = struct.pack('>iiiiiifqiiii', 0, 1, 0, 2, 1, 5 | 16 | 32 | (28 << 8), 110.14, 1, 6900000, 6900000, 79900000, 79901000)
    names = b''.join(struct.pack('>H', len(n)) + n for n in (b'', b'Legacy Road', b'Legacy Village'))
    place = struct.pack('>iiiiiB', 6900000, 79900000, 2, 0, 0, 2)
    (out / 'legacy.vlk').write_bytes(struct.pack('>iqiiiiiii', 0x564c4b01, 0, 2, 1, 2, 0, 3, 1, 0) + vertices + edge + vertices + names + place)


if __name__ == '__main__':
    make(pathlib.Path(sys.argv[1]))
