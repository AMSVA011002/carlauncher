package lk.vezel.console;

/** A verified power event permits one startup sequence, never an ordinary Home/resume event. */
final class StartupSequence {
    static final long ANNOUNCE_DELAY_MS = 25_000L;
    private static final long RECENT_POWER_MS = 120_000L, MAX_LATE_MS = 4_000L;
    static final int VOLUME = 15;

    private boolean startedThisCycle;
    private long poweredAt = -1, announceAt = -1;

    boolean powerOn(long at, long now) {
        if (startedThisCycle || !recent(at, now)) return false;
        startedThisCycle = true;
        poweredAt = at;
        return true;
    }

    boolean pending() { return poweredAt >= 0; }

    /** True once when the dashboard is ready: set the initial volume and arm the delay. */
    boolean dashboardReady(long now) {
        if (!pending() || announceAt >= 0) return false;
        if (!recent(poweredAt, now)) { cancel(); return false; }
        announceAt = now + ANNOUNCE_DELAY_MS;
        return true;
    }

    long remaining(long now) { return announceAt < 0 ? 0 : Math.max(0, announceAt - now); }

    /** Consume the cue even when the caller must skip playback. No late replay on Home. */
    boolean take(long now) {
        if (announceAt < 0 || now < announceAt) return false;
        boolean timely = now - announceAt <= MAX_LATE_MS;
        cancel();
        return timely;
    }

    void cancel() { poweredAt = announceAt = -1; }
    void powerOff() { cancel(); startedThisCycle = false; }

    static boolean recent(long at, long now) { return at >= 0 && at <= now && now - at <= RECENT_POWER_MS; }

    static boolean bootMatches(int recordedCount, int currentCount, long at, long now, long wallElapsed) {
        if (!recent(at, now)) return false;
        if (recordedCount >= 0 && currentCount >= 0) return recordedCount == currentCount;
        // Older firmware may not report a boot count. Require agreement on the two clocks.
        return wallElapsed >= 0 && Math.abs(wallElapsed - (now - at)) <= 10_000L;
    }

    static int volumeIndex(int min, int max) { return Math.min(max, Math.max(min, VOLUME)); }
}
