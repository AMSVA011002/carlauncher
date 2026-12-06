package lk.vezel.console.nav;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

import lk.vezel.console.nav.LankaMap.Place;
import lk.vezel.console.nav.LankaMap.Snap;
import lk.vezel.console.nav.LankaMap.SnapPurpose;
import lk.vezel.console.nav.LankaRegion.Point;

/** Shortest driving distance on the saved OSM graph; incoming arcs preserve mapped turn restrictions. */
public final class LankaRouter {
    private static final float END_TOLERANCE = .15f;

    private LankaRouter() {}

    public static final class Step {
        public final float at;
        public final String icon, instruction;
        Step(float at, String icon, String instruction) { this.at = at; this.icon = icon; this.instruction = instruction; }
    }

    public static final class Route {
        private final Point[] path;
        private final float[] along;
        private final int[] segmentEdges;
        public final List<Step> steps;
        public final float meters, seconds, startGap, endGap;
        Route(Builder b, float seconds, float startGap, float endGap) {
            path = b.points.toArray(new Point[0]);
            along = new float[path.length]; segmentEdges = new int[path.length];
            for (int i = 0; i < path.length; i++) { along[i] = b.distances.get(i); segmentEdges[i] = b.edges.get(i); }
            meters = along[along.length - 1]; steps = Collections.unmodifiableList(b.steps);
            this.seconds = seconds; this.startGap = startGap; this.endGap = endGap;
        }
        public int size() { return path.length; }
        public Point point(int index) { return path[index]; }
        public Point end() { return path[path.length - 1]; }

        /** Keep the nearest plausible part of the route, rather than jumping at intersecting routes. */
        public Match match(Point point, float previous, float advanceLimit) {
            return match(point, previous, advanceLimit, 0, -1);
        }

        Match match(Point point, float previous, float advanceLimit, float expected, float bearing) {
            if (path.length == 1) return new Match(0, LankaRegion.meters(point, path[0]), path[0], -1, 0);
            Match best = new Match(previous, Float.POSITIVE_INFINITY, null, -1, 0);
            float bestScore = Float.POSITIVE_INFINITY;
            float low = Math.max(0, previous - 65), high = Math.min(meters, previous + advanceLimit);
            int i = Arrays.binarySearch(along, low);
            if (i < 0) i = -i - 1;
            for (i = Math.max(1, i); i < path.length && along[i - 1] <= high; i++) {
                Point a = path[i - 1], b = path[i];
                double part = LankaRegion.fraction(point, a.lat, a.lon, b.lat, b.lon);
                float at = along[i - 1] + (float) part * (along[i] - along[i - 1]);
                if (at < low || at > high) continue;
                Point onRoad = new Point(LankaRegion.interpolate(a.lat, b.lat, part), LankaRegion.interpolate(a.lon, b.lon, part));
                float gap = LankaRegion.meters(point, onRoad);
                float angle = LankaRegion.validBearing(bearing) ? LankaRegion.angle(LankaRegion.bearing(a, b), bearing) : 0;
                float score = gap + angle * .30f + Math.abs(at - previous - expected) * .10f;
                if (score < bestScore) { best = new Match(at, gap, onRoad, segmentEdges[i], angle); bestScore = score; }
            }
            return best;
        }

        public int nextIndex(float traveled) {
            int a = 1, b = steps.size() - 1;
            while (a < b) {
                int mid = (a + b) >>> 1;
                if (steps.get(mid).at < traveled - 7) a = mid + 1;
                else b = mid;
            }
            return a;
        }
    }

    public static final class Match {
        public final float along, gap;
        public final Point point;
        final int edge;
        final float angle;
        Match(float along, float gap, Point point, int edge, float angle) {
            this.along = along; this.gap = gap; this.point = point; this.edge = edge; this.angle = angle;
        }
    }

    public static final class NoRoute extends IOException {
        NoRoute(String message) { super(message); }
    }

    public static Route route(LankaMap map, Point origin, Point destination) throws IOException {
        return routeToPlace(map, origin, destination == null ? null : Place.pin(destination));
    }

    public static Route routeToPlace(LankaMap map, Point origin, Place destination) throws IOException {
        return route(map, origin, destination, 900, -1);
    }

    public static Route routeFromGps(LankaMap map, LankaGuidance.Fix fix, Place destination, long now) throws IOException {
        if (fix == null || !fix.usable(now)) throw new NoRoute("Wait for a fresh, precise GPS fix, or set a start for preview.");
        return route(map, fix.point, destination, Math.max(32, Math.min(75, 12 + fix.accuracy * 2.6f)), fix.bearing);
    }

    private static Route route(LankaMap map, Point origin, Place destination, float radius, float bearing) throws IOException {
        if (origin == null || !origin.covered() || destination == null || !destination.point.covered()) throw new NoRoute("Navigation only covers Sri Lanka.");
        SnapPurpose end = destination.rank == 5 || destination.rank == 7 ? SnapPurpose.DESTINATION_PIN : SnapPurpose.DESTINATION_PLACE;
        Snap from = map.snap(origin, radius, bearing, SnapPurpose.START), to = map.snap(destination.point, 900, -1, end);
        if (from == null) throw new NoRoute(LankaRegion.validBearing(bearing)
                ? "No mapped road matches your direction of travel. Wait for a better fix or use a preview start."
                : "No mapped driving road near the start. Choose a point on a road.");
        if (to == null) throw new NoRoute("No mapped driving road near the destination. Choose a point on a road.");
        return new Search(map, from, to, LankaRegion.validBearing(bearing)).calculate();
    }

    private static final class State {
        final int arc;
        final float meters, estimate;
        State(int arc, float meters, float estimate) { this.arc = arc; this.meters = meters; this.estimate = estimate; }
    }

    private static final class Search {
        final LankaMap map;
        final Snap from, to;
        final int finishNode;
        final boolean directed;
        final float[] best;
        final int[] parent;
        final PriorityQueue<State> todo = new PriorityQueue<>(128, (a, b) -> Float.compare(a.estimate, b.estimate));
        float arrivalMeters = Float.POSITIVE_INFINITY;
        int last = -1, partial = -1;

        Search(LankaMap map, Snap from, Snap to, boolean directed) {
            this.map = map; this.from = from; this.to = to; this.directed = directed;
            finishNode = endpoint(to);
            best = new float[map.edgeCount() * 2]; Arrays.fill(best, Float.POSITIVE_INFINITY);
            parent = new int[best.length];
        }

        private int endpoint(Snap p) {
            if (p.along <= END_TOLERANCE) return map.from(p.edge);
            if (map.length(p.edge) - p.along <= END_TOLERANCE) return map.to(p.edge);
            return -1;
        }
        private void improve(int lastArc, int finishArc, float meters) {
            if (meters < arrivalMeters) { arrivalMeters = meters; last = lastArc; partial = finishArc; }
        }
        Route calculate() throws IOException {
            if (from.edge == to.edge) {
                float delta = to.along - from.along;
                if (delta >= 0 && from.allows(from.edge << 1)) improve(-1, from.edge << 1, delta);
                if (delta <= 0 && from.allows((from.edge << 1) | 1)) improve(-1, (from.edge << 1) | 1, -delta);
            }
            int start = endpoint(from);
            if (start >= 0 && start == finishNode) improve(-1, -1, 0);
            if (start >= 0 && !directed) expand(start, -1, 0);
            else {
                int e = from.edge, arc = e << 1;
                // A zero-length incoming leg at a junction still carries its mapped turn rules.
                if (from.allows(arc)) offer(arc, -1, Math.max(0, map.length(e) - from.along));
                if (from.allows(arc | 1)) offer(arc | 1, -1, from.along);
            }
            int polls = 0;
            while (!todo.isEmpty()) {
                if ((polls++ & 1023) == 0) LankaCompiler.interrupted();
                State s = todo.remove();
                if (s.estimate >= arrivalMeters) break;
                if (s.meters != best[s.arc]) continue;
                expand(map.end(s.arc), s.arc, s.meters);
            }
            if (Float.isInfinite(arrivalMeters)) throw new NoRoute("No connected driving route. Try a nearby public road or another destination.");
            List<Integer> legs = new ArrayList<>();
            for (int a = last; a >= 0; a = parent[a]) legs.add(a);
            Collections.reverse(legs);
            if (partial >= 0) legs.add(partial);
            return make(legs);
        }

        private void expand(int node, int incoming, float meters) {
            if (node == finishNode) improve(incoming, -1, meters);
            for (int i = map.junctions[node]; i < map.junctions[node + 1]; i++) {
                int arc = map.arcs[i], edge = arc >>> 1;
                if (!map.turn(node, incoming, arc)) continue;
                if (edge == to.edge) {
                    float length = (arc & 1) == 0 ? to.along : Math.max(0, map.length(edge) - to.along);
                    improve(incoming, arc, meters + length);
                }
                offer(arc, incoming, meters + map.length(edge));
            }
        }

        private void offer(int arc, int fromArc, float meters) {
            if (meters >= best[arc]) return;
            int end = map.end(arc);
            // Leave room for rounding in stored edge lengths and snapped endpoints.
            float straight = LankaRegion.meters(map.nodeLat(end), map.nodeLon(end), to.point.lat, to.point.lon);
            float target = Math.max(0, straight * .9999f - .25f);
            if (meters + target >= arrivalMeters) return;
            best[arc] = meters; parent[arc] = fromArc;
            todo.add(new State(arc, meters, meters + target));
        }

        Route make(List<Integer> arcs) {
            Builder builder = new Builder();
            builder.add(from.point, -1);
            String firstRoad = "";
            float seconds = 0;
            for (int i = 0; i < arcs.size(); i++) {
                int arc = arcs.get(i), e = arc >>> 1;
                boolean forward = (arc & 1) == 0;
                float length = map.length(e), start = i == 0 && e == from.edge ? from.along : forward ? 0 : length;
                boolean finishing = i == arcs.size() - 1 && partial >= 0;
                float stop = finishing ? to.along : forward ? length : 0;
                float low = Math.min(start, stop), high = Math.max(start, stop);
                int count = map.shapeCount(e), point = forward ? 0 : count - 1, inc = forward ? 1 : -1;
                float walked = forward ? 0 : length, at = builder.distance;
                for (int j = 1; j < count; j++, point += inc) {
                    int next = point + inc;
                    int y = map.lat(e, next), x = map.lon(e, next);
                    walked += inc * LankaRegion.meters(map.lat(e, point), map.lon(e, point), y, x);
                    if (walked > low + END_TOLERANCE && walked < high - END_TOLERANCE) builder.add(new Point(y, x), e);
                }
                builder.add(finishing ? to.point : new Point(map.lat(e, forward ? count - 1 : 0), map.lon(e, forward ? count - 1 : 0)), e);
                if (builder.distance <= at) continue;
                // Speed and turn delays estimate arrival time only, not the shortest-path cost.
                seconds += (builder.distance - at) * 3.6f / map.speed(e);
                if (at == 0) firstRoad = map.roadName(e);
                if (i > 0) {
                    if ((arcs.get(i - 1) ^ 1) == arc) seconds += 18;
                    Step turn = LankaManeuvers.turn(map, arcs, i, at);
                    if (turn != null) builder.steps.add(turn);
                }
            }
            builder.add(to.point, to.edge);
            builder.steps.add(0, LankaManeuvers.start(builder.points, firstRoad));
            builder.steps.add(new Step(builder.distance, "●", "Arrive near your destination"));
            return new Route(builder, seconds, from.gap, to.gap);
        }
    }

    private static final class Builder {
        final List<Point> points = new ArrayList<>();
        final List<Float> distances = new ArrayList<>();
        final List<Integer> edges = new ArrayList<>();
        final List<Step> steps = new ArrayList<>();
        float distance;
        void add(Point point, int edge) {
            if (!points.isEmpty()) {
                float segment = LankaRegion.meters(points.get(points.size() - 1), point);
                if (segment <= 0) return;
                distance += segment;
            }
            points.add(point); distances.add(distance); edges.add(edge);
        }
    }
}
