package lk.vezel.console.nav;

import java.util.List;

import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter.Step;

/** Derive readable instructions from the chosen arcs, without inferring lane or signage data. */
final class LankaManeuvers {
    private static final String[] COMPASS = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};

    private LankaManeuvers() {}

    static Step start(List<Point> path, String road) {
        if (path.size() < 2) return new Step(0, "●", "Start on the destination road");
        String dir = COMPASS[Math.round(LankaRegion.bearing(path.get(0), path.get(1)) / 45) % 8];
        return new Step(0, "↑", "Head " + dir + (road.isEmpty() ? " along the route" : " on " + road));
    }

    static Step turn(LankaMap map, List<Integer> arcs, int i, float at) {
        int previous = arcs.get(i - 1), arc = arcs.get(i), before = previous >>> 1, next = arc >>> 1;
        String road = map.roadName(next);
        if (map.roundabout(next)) {
            if (map.roundabout(before)) return null;
            int exit = roundaboutExit(map, arcs, i);
            return new Step(at, "↻", exit > 0 ? "At the roundabout, take exit " + exit : "Enter the roundabout");
        }
        if (map.roundabout(before)) return new Step(at, "↗", onto("Exit the roundabout", road));
        if ((previous ^ 1) == arc) return new Step(at, "↶", "Make a U-turn where permitted");
        if (map.link(next) && !map.link(before)) {
            String message = map.category(before) == 0 ? "Take the exit" : "Take the ramp";
            String sign = map.signpost(next);
            return new Step(at, "↗", sign.isEmpty() ? onto(message, road) : message + " toward " + sign);
        }
        if (map.link(before) && !map.link(next) && map.category(next) == 0) {
            return new Step(at, "⇡", road.isEmpty() ? "Join the expressway" : "Join " + road);
        }
        int node = map.end(previous);
        if (map.way(before) == map.way(next) && map.junctions[node + 1] - map.junctions[node] <= 2) return null;
        float approach = heading(map, previous, false), departure = heading(map, arc, true);
        float angle = (departure - approach + 540) % 360 - 180, abs = Math.abs(angle);
        boolean right = angle > 0;
        if (abs < 17) {
            if (road.isEmpty() || road.equals(map.roadName(before))) return null;
            return new Step(at, "↑", "Continue onto " + road);
        }
        if (abs < 44) {
            if (!hasFork(map, node, previous, arc, approach)) {
                if (road.isEmpty() || road.equals(map.roadName(before))) return null;
                return new Step(at, right ? "↗" : "↖", onto(right ? "Bear right" : "Bear left", road));
            }
            return new Step(at, right ? "↗" : "↖", onto(right ? "Keep right" : "Keep left", road));
        }
        if (abs >= 156) return new Step(at, "↶", onto("Turn sharply " + (right ? "right" : "left"), road));
        return new Step(at, right ? "→" : "←", onto(right ? "Turn right" : "Turn left", road));
    }

    private static boolean hasFork(LankaMap map, int node, int incoming, int chosen, float onward) {
        for (int j = map.junctions[node]; j < map.junctions[node + 1]; j++) {
            int alternate = map.arcs[j];
            if (alternate != chosen && alternate != (incoming ^ 1) && map.turn(node, incoming, alternate)
                    && LankaRegion.angle(onward, heading(map, alternate, true)) <= 48) return true;
        }
        return false;
    }

    private static int roundaboutExit(LankaMap map, List<Integer> arcs, int first) {
        int approach = arcs.get(first - 1), enter = map.end(approach), count = 0;
        // A shared entry/exit vertex or multiple exits at one vertex make numbering ambiguous.
        for (int j = map.junctions[enter]; j < map.junctions[enter + 1]; j++) {
            int candidate = map.arcs[j];
            if (candidate != (approach ^ 1) && candidate != arcs.get(first)) return 0;
        }
        for (int i = first; i + 1 < arcs.size() && i - first < 80; i++) {
            int current = arcs.get(i), next = arcs.get(i + 1), node = map.end(current), exits = 0, continuation = 0;
            if (node == enter) return 0;
            for (int j = map.junctions[node]; j < map.junctions[node + 1]; j++) {
                int option = map.arcs[j];
                if (option == (current ^ 1)) continue;
                if (!map.turn(node, current, option)) return 0;
                if (map.roundabout(option >>> 1)) continuation++;
                else exits++;
            }
            if (continuation != 1 || exits > 1) return 0;
            count += exits;
            if (!map.roundabout(next >>> 1)) return count;
        }
        return 0;
    }

    /** Average roughly 14 m of road on either side of the junction instead of a tiny shape segment. */
    private static float heading(LankaMap map, int arc, boolean atStart) {
        int edge = arc >>> 1, size = map.shapeCount(edge);
        boolean atFirst = ((arc & 1) == 0) == atStart;
        int index = atFirst ? 0 : size - 1, inc = atFirst ? 1 : -1;
        int y0 = map.lat(edge, index), x0 = map.lon(edge, index), y = y0, x = x0;
        float remaining = 14;
        for (int j = 1; j < size; j++) {
            index += inc;
            int nextY = map.lat(edge, index), nextX = map.lon(edge, index);
            float distance = LankaRegion.meters(y, x, nextY, nextX);
            if (distance >= remaining) {
                double t = remaining / distance;
                y = LankaRegion.interpolate(y, nextY, t); x = LankaRegion.interpolate(x, nextX, t);
                break;
            }
            remaining -= distance; y = nextY; x = nextX;
        }
        return atStart ? LankaRegion.bearing(y0, x0, y, x) : LankaRegion.bearing(y, x, y0, x0);
    }

    private static String onto(String text, String name) { return name.isEmpty() ? text : text + " · " + name; }
}
