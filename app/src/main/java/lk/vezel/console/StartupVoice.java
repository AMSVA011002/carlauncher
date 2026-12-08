package lk.vezel.console;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/** Process-wide timer driven by Android's elapsed and awake time, independent of ignition and screen broadcasts. */
final class StartupVoice {
    private static final String TAG = "VezelStartup", VOICE = "startup_voice";
    private static final long SAMPLE_MS = 1_000L, CHECKPOINT_MS = 30_000L, PLAYBACK_TIMEOUT_MS = 45_000L;
    private static StartupVoice instance;

    static StartupVoice get(Context context) {
        if (instance == null) instance = new StartupVoice(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences settings, saved;
    private final PowerManager power;
    private final DriveAudio audio;
    private final StartupSequence timer;
    private final int bootCount;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable monitor = () -> update(false);
    private final Runnable playbackTimeout = this::stopAnnouncement;
    private StartupAnnouncementService foreground;
    private boolean layoutSeen, startingService, announcing;
    private long lastCheckpoint = StartupSequence.NONE;

    private StartupVoice(Context app) {
        this.app = app;
        power = app.getSystemService(PowerManager.class);
        audio = new DriveAudio(app);
        settings = app.getSharedPreferences(DashboardActivity.SETTINGS_NAME, Context.MODE_PRIVATE);
        saved = app.getSharedPreferences("vezel_startup_cycle", Context.MODE_PRIVATE);
        StartupSequence.Clock previous = new StartupSequence.Clock(saved.getLong("saved_at", -1), saved.getLong("saved_uptime", -1));
        StartupSequence.Clock now = readClock();
        int previousCount = saved.getInt("boot_count", -1);
        bootCount = readBootCount(app);
        if (StartupSequence.sameBoot(previousCount, bootCount, previous, now,
                System.currentTimeMillis() - saved.getLong("saved_wall", 0))) {
            // Keep knowledge of an already-open launcher when upgrading. Don't play a trigger-based deadline from 1.9.8.
            boolean ready = saved.getBoolean("timer_ready", saved.getLong("ready_at", -1) >= 0);
            timer = new StartupSequence(false, ready, previous, saved.getLong("timer_deadline", -1));
            lastCheckpoint = previous.elapsed;
        } else timer = new StartupSequence(StartupSequence.newBoot(previousCount, bootCount, previous, now));
    }

    private static StartupSequence.Clock readClock() {
        return new StartupSequence.Clock(SystemClock.elapsedRealtime(), SystemClock.uptimeMillis());
    }

    private static int readBootCount(Context app) {
        // API 24 made this settings key public. It is also readable on some older firmware.
        try { return Settings.Global.getInt(app.getContentResolver(), "boot_count", -1); }
        catch (RuntimeException unavailable) { return -1; }
    }

    boolean enabled() { return settings.getBoolean(VOICE, true); }
    void setEnabled(boolean enabled) {
        settings.edit().putBoolean(VOICE, enabled).apply();
        update(false);
    }

    /** Repeated layouts/resumes don't restart the countdown. All calls and callbacks are on main. */
    void dashboardReady() { layoutSeen = true; update(true); }

    private boolean interactive() { return power == null || power.isInteractive(); }

    private void update(boolean mayStartService) {
        main.removeCallbacks(monitor);
        boolean lit = interactive(), enabled = enabled(), wasReady = timer.ready();
        StartupSequence.Clock now = readClock();
        StartupSequence.Start start = timer.sample(now, lit, layoutSeen);
        boolean newStart = start != StartupSequence.Start.NONE;
        if (newStart) {
            stopAnnouncement();
            audio.setStartupVolume();
            Log.i(TAG, (start == StartupSequence.Start.REBOOT ? "Android restart" : "Measured deep-sleep wake")
                    + (enabled ? "; startup voice due in 30 seconds" : "; automatic voice disabled"));
        }
        boolean cancelled = !enabled && timer.discardVoice();
        if (!lit || !enabled) stopAnnouncement();
        if (enabled && lit && timer.deadline() >= 0 && now.elapsed >= timer.deadline()) {
            boolean due = timer.take(now.elapsed, true);
            // Commit consumption before requesting focus, so process recreation can't replay the recording.
            if (!checkpoint().commit()) Log.w(TAG, "Could not save startup announcement state");
            if (due) play();
            else Log.i(TAG, "Expired startup timer; not replaying on a later Home visit");
        } else if (timer.ready() && (newStart || !wasReady || cancelled || (lit && now.elapsed - lastCheckpoint >= CHECKPOINT_MS))) {
            checkpoint().apply();
        }
        keepForeground(lit && enabled && (timer.deadline() >= 0 || announcing), mayStartService || newStart);
        if (layoutSeen || timer.ready()) {
            // Handler waits in awake time, so this won't wake a suspended device or hold a wake lock.
            long wait = lit && timer.deadline() >= 0
                    ? Math.min(SAMPLE_MS, Math.max(1L, timer.deadline() - SystemClock.elapsedRealtime())) : SAMPLE_MS;
            main.postDelayed(monitor, wait);
        }
    }

    private void play() {
        // Don't check whether Music/Radio is in front or send it transport commands. Use Android audio focus.
        announcing = true;
        main.postDelayed(playbackTimeout, PLAYBACK_TIMEOUT_MS);
        audio.play(DriveAudio.Cue.STARTUP, this::announcementEnded);
    }

    private void stopAnnouncement() { audio.stopStartup(); }

    private void announcementEnded() {
        announcing = false;
        main.removeCallbacks(playbackTimeout);
        keepForeground(interactive() && enabled() && timer.deadline() >= 0, false);
    }

    private SharedPreferences.Editor checkpoint() {
        StartupSequence.Clock clock = timer.lastInteractive();
        lastCheckpoint = clock.elapsed;
        return saved.edit().putInt("boot_count", bootCount).putLong("saved_at", clock.elapsed)
                .putLong("saved_uptime", clock.uptime).putLong("saved_wall", System.currentTimeMillis())
                .putBoolean("timer_ready", timer.ready()).putLong("timer_deadline", timer.deadline());
    }

    private void keepForeground(boolean wanted, boolean mayStart) {
        if (!wanted) {
            if (foreground != null) {
                foreground.stopSelf();
                foreground = null;
            }
        } else if (mayStart && foreground == null && !startingService) {
            // Only keep a service during the timer and recording. No continuously running sleep service.
            Intent intent = new Intent(app, StartupAnnouncementService.class);
            try {
                startingService = true;
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent);
                else app.startService(intent);
            } catch (RuntimeException denied) {
                startingService = false;
                // A background wake may not be allowed to start a foreground service. Still use the app timer.
                Log.w(TAG, "Could not protect the startup countdown in the background", denied);
            }
        }
    }

    void foregroundStarted(StartupAnnouncementService service, boolean available) {
        startingService = false;
        if (available) {
            foreground = service;
            update(false);
        } else service.stopSelf();
    }

    void foregroundStopped(StartupAnnouncementService service) { if (foreground == service) foreground = null; }
}
