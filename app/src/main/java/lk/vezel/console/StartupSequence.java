package lk.vezel.console;

/** One 30-second countdown per measured restart or deep-sleep wake. No power broadcasts. */
final class StartupSequence {
    enum Start { NONE, REBOOT, SLEEP_WAKE }

    static final long ANNOUNCE_DELAY_MS = 30_000L;
    static final long NONE = -1L;
    private static final long MIN_SLEEP_MS = 8_000L, MAX_AWAKE_GAP_MS = 90_000L;
    private static final long EARLY_BOOT_MS = 120_000L, MAX_LATE_MS = 15_000L;
    private static final int VOLUME = 15;

    static final class Clock {
        final long elapsed, uptime;

        Clock(long elapsed, long uptime) { this.elapsed = elapsed; this.uptime = uptime; }

        boolean resetSince(Clock previous) {
            return elapsed < previous.elapsed || uptime < previous.uptime;
        }

        boolean resumedSince(Clock previous) {
            if (previous == null || previous.uptime < 0 || resetSince(previous)) return false;
            long awakeGap = uptime - previous.uptime;
            // elapsedRealtime includes suspend. uptimeMillis only advances while the CPU is awake.
            // Ignore old checkpoints so that reopening Home long after a wake can't replay a stale cue.
            return awakeGap <= MAX_AWAKE_GAP_MS && elapsed - previous.elapsed - awakeGap >= MIN_SLEEP_MS;
        }
    }

    private boolean ready, newBoot;
    private Clock lastInteractive;
    private long deadline;

    StartupSequence(boolean newBoot) { this(newBoot, false, null, NONE); }

    StartupSequence(boolean newBoot, boolean ready, Clock lastInteractive, long deadline) {
        this.newBoot = newBoot;
        this.ready = ready;
        this.lastInteractive = lastInteractive;
        this.deadline = deadline;
    }

    /** An interactive layout supplies readiness, not evidence of a new start. */
    Start sample(Clock now, boolean interactive, boolean dashboardReady) {
        if (!interactive || (!ready && !dashboardReady)) return Start.NONE;
        Start start = newBoot ? Start.REBOOT
                : ready && now.resumedSince(lastInteractive) ? Start.SLEEP_WAKE : Start.NONE;
        newBoot = false;
        ready = true;
        lastInteractive = now;
        if (start != Start.NONE) deadline = now.elapsed + ANNOUNCE_DELAY_MS;
        return start;
    }

    boolean ready() { return ready; }
    Clock lastInteractive() { return lastInteractive; }
    long deadline() { return deadline; }

    boolean take(long now, boolean interactive) {
        if (!interactive || deadline < 0 || now < deadline) return false;
        boolean timely = now - deadline <= MAX_LATE_MS;
        discardVoice();
        return timely;
    }

    boolean discardVoice() {
        if (deadline < 0) return false;
        deadline = NONE;
        return true;
    }

    static boolean newBoot(int previousCount, int currentCount, Clock previous, Clock now) {
        if (previous.elapsed < 0) return now.elapsed <= EARLY_BOOT_MS;
        return now.resetSince(previous) || (previousCount >= 0 && currentCount >= 0 && previousCount != currentCount);
    }

    static boolean sameBoot(int previousCount, int currentCount, Clock previous, Clock now, long wallElapsed) {
        if (previous.elapsed < 0 || now.resetSince(previous)) return false;
        if (previousCount >= 0 && currentCount >= 0) return previousCount == currentCount;
        // Wall time is only a sanity check for restoring state on older units. Changing the clock isn't a reboot.
        return wallElapsed >= 0 && Math.abs(wallElapsed - (now.elapsed - previous.elapsed)) <= 10_000L;
    }

    static int volumeIndex(int min, int max) { return Math.min(max, Math.max(min, VOLUME)); }
}
