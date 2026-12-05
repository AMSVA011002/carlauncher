package lk.vezel.console.nav;

import lk.vezel.console.nav.LankaMap.Snap;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter.Match;
import lk.vezel.console.nav.LankaRouter.Route;

/** Position-only estimates: pause on weak fixes and require corroboration before rerouting or arriving. */
public final class LankaGuidance {
    private static final long MAX_FIX_AGE = 4_000, MIN_SAMPLE_INTERVAL = 500;
    private static final float MAX_ACCURACY = 25;
    public enum State { WAITING, ON_ROUTE, CHECKING, OFF_ROUTE, ARRIVED }

    /** All times are monotonic milliseconds. Unknown speed is -1; unknown bearing accuracy is NaN. */
    public static final class Fix {
        public final Point point;
        public final long time;
        public final float accuracy, speed, bearing;

        public Fix(Point point, long time, float accuracy, float speed, float bearing, float bearingAccuracy) {
            this.point = point; this.time = time;
            this.accuracy = accuracy >= 0 && !Float.isInfinite(accuracy) ? accuracy : Float.POSITIVE_INFINITY;
            this.speed = speed >= 0 && speed <= 65 ? speed : -1;
            this.bearing = this.accuracy <= 20 && this.speed >= 3.5f && LankaRegion.validBearing(bearing)
                    && (Float.isNaN(bearingAccuracy) || (bearingAccuracy >= 0 && bearingAccuracy <= 35)) ? bearing : -1;
        }

        public boolean fresh(long now) { return point != null && time > 0 && now >= time && now - time <= MAX_FIX_AGE; }
        public boolean usable(long now) { return fresh(now) && accuracy <= MAX_ACCURACY && point.covered(); }
    }

    private final LankaMap map;
    private final Route route;
    private long lastSeen = -1, lastMatched, offSince;
    private int offSamples, arrivalSamples;
    private float traveled;
    private Point matchedPoint;
    private State state = State.WAITING;

    public LankaGuidance(LankaMap map, Route route, long startTime) {
        this.map = map; this.route = route; lastMatched = startTime;
    }

    public State state() { return state; }
    public float traveled() { return traveled; }
    public Point matchedPoint() { return matchedPoint; }

    public void update(Fix fix, long now) {
        if (state == State.ARRIVED) return;
        if (fix == null || !fix.usable(now)) {
            state = State.WAITING; matchedPoint = null; offSamples = arrivalSamples = 0;
            return;
        }
        if (lastSeen >= 0 && fix.time - lastSeen < MIN_SAMPLE_INTERVAL) return;
        if (lastSeen >= 0 && fix.time - lastSeen > MAX_FIX_AGE) offSamples = arrivalSamples = 0;
        lastSeen = fix.time;

        float seconds = Math.max(0, (fix.time - lastMatched) / 1000f);
        float speedBound = fix.speed >= 0 ? fix.speed + 7 : 39;
        if (seconds > 4) speedBound = Math.max(28, speedBound); // Speed at the end of an outage is not an average.
        float advance = Math.min(1200, Math.max(20, speedBound * seconds + 10 + fix.accuracy * 1.8f));
        float expected = fix.speed >= 0 && seconds <= 4 ? fix.speed * seconds : 0;
        Match m = route.match(fix.point, traveled, advance, expected, fix.bearing);
        float tolerance = 14 + fix.accuracy * 1.1f;
        if (m.gap > tolerance || m.angle > 105 || clearlyOnAnotherRoad(fix, m)) {
            matchedPoint = null; arrivalSamples = 0;
            if (offSamples == 0) offSince = fix.time;
            offSamples++;
            state = offSamples >= 3 && fix.time - offSince >= 1_700 ? State.OFF_ROUTE : State.CHECKING;
            return;
        }

        // Don't walk down the route on stationary GPS jitter or move a turn prompt backwards.
        if (fix.speed < 0 || fix.speed >= 1.1f) traveled = Math.max(traveled, m.along);
        lastMatched = fix.time; offSamples = 0; state = State.ON_ROUTE;
        matchedPoint = m.gap <= Math.min(18, 5 + fix.accuracy) ? m.point : null;
        float arrivalRadius = Math.min(23, 10 + fix.accuracy * .65f);
        if (route.meters - traveled <= arrivalRadius && LankaRegion.meters(fix.point, route.end()) <= arrivalRadius) {
            if (++arrivalSamples >= 2) state = State.ARRIVED;
        } else arrivalSamples = 0;
    }

    private boolean clearlyOnAnotherRoad(Fix fix, Match match) {
        if (match.edge < 0 || fix.bearing < 0 || fix.accuracy > 15) return false;
        float margin = Math.max(8, fix.accuracy * 1.2f);
        if (match.gap <= margin + 3) return false;
        Snap other = map.snap(fix.point, Math.min(36, match.gap), fix.bearing, LankaMap.SnapPurpose.START);
        return other != null && other.edge != match.edge && other.gap <= Math.max(6, fix.accuracy)
                && other.score + margin < match.gap + match.angle * .30f;
    }

    /** Distance for a visual 'Now' cue; leave more reaction distance at higher road speeds. */
    public static float turnLead(float speed) { return Math.min(42, Math.max(13, speed * 1.7f)); }
}
