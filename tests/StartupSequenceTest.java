package lk.vezel.console;

import static lk.vezel.console.StartupSequence.Start.NONE;
import static lk.vezel.console.StartupSequence.Start.REBOOT;
import static lk.vezel.console.StartupSequence.Start.SLEEP_WAKE;

public final class StartupSequenceTest {
    public static void main(String[] args) {
        rebootTimer();
        ordinaryHome();
        sleepWithoutBroadcasts();
        checkpointRestore();
        darkDisplayAndCancellation();
        bootIdentity();
        System.out.println("Time-based startup: 30-second reboot and measured sleep timers, one-shot playback and Home deduplication passed.");
    }

    private static void rebootTimer() {
        StartupSequence start = new StartupSequence(true);
        check(start.sample(clock(9_000, 8_000), true, false) == NONE, "Wait for the dashboard, not just Android uptime");
        check(start.sample(clock(13_000, 12_000), false, true) == NONE, "Wait until the dashboard can be seen");
        check(start.sample(clock(17_000, 16_000), true, true) == REBOOT && start.deadline() == 47_000,
                "Time 30 seconds from the first interactive layout, with no boot broadcast");
        check(start.sample(clock(21_000, 20_000), true, true) == NONE && start.deadline() == 47_000,
                "Opening the launcher again doesn't restart the timer");
        // Music or Radio is now in front. There is no additional dashboard or foreground requirement.
        check(start.sample(clock(47_000, 46_000), true, false) == NONE && !start.take(46_999, true)
                && start.take(47_000, true) && !start.take(47_001, true), "Only one cue at the 30-second deadline");
    }

    private static void ordinaryHome() {
        StartupSequence start = new StartupSequence(false);
        check(start.sample(clock(300_000, 290_000), true, true) == NONE, "An ordinary start of the app is not an Android reboot");
        check(start.sample(clock(920_000, 910_000), true, true) == NONE, "A long Radio session with the unit awake isn't sleep");
        start.sample(clock(921_000, 911_000), false, false);
        check(start.sample(clock(980_000, 970_000), true, true) == NONE,
                "A dark display without actual system suspend isn't a wake cue");
        check(!start.take(1_020_000, true), "Ordinary Home, relayouts and screen changes don't queue an announcement");
    }

    private static void sleepWithoutBroadcasts() {
        StartupSequence start = new StartupSequence(false);
        start.sample(clock(300_000, 299_000), true, true);
        check(start.sample(clock(308_500, 299_501), true, false) == NONE, "7,999 ms suspended does not qualify");
        check(start.sample(clock(317_000, 300_001), true, false) == SLEEP_WAKE && start.deadline() == 347_000,
                "Measure eight seconds of sleep even when Android reports the display is still interactive");
        check(start.sample(clock(317_002, 300_003), true, true) == NONE && start.deadline() == 347_000,
                "Repeated Home/clock samples see the same wake, not another cycle");
        check(!start.take(346_999, true) && start.take(347_000, true), "Wake timer counts 30 seconds from first wake observation");
        start.sample(clock(500_000, 483_001), true, false);
        check(start.sample(clock(3_500_000, 483_801), true, false) == SLEEP_WAKE && start.take(3_530_000, true),
                "A second real sleep gets a new announcement");
    }

    private static void checkpointRestore() {
        StartupSequence start = new StartupSequence(false);
        start.sample(clock(900_000, 880_000), true, true);
        // A dark screen does not overwrite the last interactive checkpoint between suspend periods.
        start.sample(clock(990_000, 882_000), false, false);
        start = new StartupSequence(false, start.ready(), start.lastInteractive(), start.deadline());
        check(start.sample(clock(1_800_000, 902_000), true, true) == SLEEP_WAKE, "Restore the time baseline across process recreation");
        start = new StartupSequence(false, start.ready(), start.lastInteractive(), start.deadline());
        check(start.sample(clock(1_820_000, 922_000), true, true) == NONE && start.deadline() == 1_830_000,
                "Restore the original deadline, not another 30 seconds on Home");
        check(start.take(1_830_000, true), "Play the restored deadline once");
        start = new StartupSequence(false, start.ready(), start.lastInteractive(), start.deadline());
        check(start.sample(clock(1_833_000, 935_000), true, true) == NONE && !start.take(1_833_000, true),
                "Keep the consumed state across another recreation");

        StartupSequence overdue = new StartupSequence(false, true, clock(600_000, 500_000), -1);
        check(overdue.sample(clock(2_400_000, 620_000), true, true) == NONE,
                "A saved sleep gap with over 90 seconds of awake time isn't a fresh wake on Home");
        StartupSequence migrated = new StartupSequence(false, true, clock(600_000, -1), -1);
        check(migrated.sample(clock(2_400_000, 620_000), true, true) == NONE,
                "An old install without an awake-time checkpoint cannot invent a sleep gap");
    }

    private static void darkDisplayAndCancellation() {
        StartupSequence start = new StartupSequence(true);
        start.sample(clock(15_000, 15_000), true, true);
        start.sample(clock(24_000, 24_000), false, false);
        check(!start.take(45_000, false), "Never start the recording while the display is not interactive");
        check(start.sample(clock(600_000, 24_900), true, false) == SLEEP_WAKE && start.deadline() == 630_000,
                "Actual sleep replaces a pre-sleep deadline instead of playing an old cue immediately");
        check(!start.take(600_000, true) && start.take(630_000, true), "Play once at the new wake deadline");

        StartupSequence stale = new StartupSequence(true);
        stale.sample(clock(15_000, 15_000), true, true);
        check(!stale.take(65_000, true) && !stale.take(66_000, true), "Expire a stale countdown rather than surprising the next Home visit");
        StartupSequence disabled = new StartupSequence(true);
        disabled.sample(clock(15_000, 15_000), true, true);
        check(disabled.discardVoice() && !disabled.take(45_000, true), "Turning off automatic playback cancels the timer");
        check(disabled.sample(clock(46_000, 46_000), true, true) == NONE, "Reopening Settings does not re-arm it");
    }

    private static void bootIdentity() {
        check(StartupSequence.newBoot(7, 8, clock(20_000, 19_000), clock(500_000, 490_000)), "System boot count can detect a slow restart");
        check(StartupSequence.newBoot(-1, -1, clock(600_000, 400_000), clock(50_000, 45_000)), "Clock reset works without the Android boot count");
        check(StartupSequence.newBoot(-1, -1, clock(100_000, 96_000), clock(200_000, 90_000)), "A reset on either monotonic clock is enough");
        check(StartupSequence.newBoot(-1, -1, clock(-1, -1), clock(60_000, 59_000)), "First install at recent boot can start without broadcasts");
        check(!StartupSequence.newBoot(-1, -1, clock(-1, -1), clock(420_000, 400_000)), "A first app launch later in an existing boot is not a restart");
        check(!StartupSequence.newBoot(7, 7, clock(20_000, 19_000), clock(500_000, 490_000)), "Changing wall time doesn't manufacture a reboot");
        check(StartupSequence.sameBoot(7, 7, clock(12_000, 11_000), clock(500_000, 490_000), -1)
                && !StartupSequence.sameBoot(7, 8, clock(12_000, 11_000), clock(500_000, 490_000), 488_000), "Match the boot count if readable");
        check(StartupSequence.sameBoot(-1, -1, clock(30_000, 29_000), clock(60_000, 59_000), 30_000)
                && !StartupSequence.sameBoot(-1, -1, clock(30_000, 29_000), clock(60_000, 59_000), 60_000),
                "Older firmware restores old deadlines only if both epochs are consistent");
        check(StartupSequence.volumeIndex(0, 30) == 15 && StartupSequence.volumeIndex(0, 12) == 12, "Retain the volume level and route clamp");
    }

    private static StartupSequence.Clock clock(long elapsed, long uptime) { return new StartupSequence.Clock(elapsed, uptime); }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
