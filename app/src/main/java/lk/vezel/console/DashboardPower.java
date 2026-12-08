package lk.vezel.console;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/** Display and optional ACC events for the dashboard UI and Welcome/Good Bye, not the startup voice. */
final class DashboardPower {
    enum Event { SCREEN_OFF, SCREEN_ON, SCREEN_WAKE, ACC_OFF, ACC_ON, SHUTDOWN }
    interface Listener { void powerChanged(Event event); }

    private static DashboardPower instance;

    static DashboardPower get(Context context) {
        if (instance == null) instance = new DashboardPower(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences settings;
    private final PowerManager power;
    private final PowerCue ignition = new PowerCue();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private BroadcastReceiver ignitionReceiver;
    private long screenOffAt = -1;
    private boolean shuttingDown;

    private DashboardPower(Context app) {
        this.app = app;
        settings = app.getSharedPreferences(DashboardActivity.SETTINGS_NAME, Context.MODE_PRIVATE);
        power = app.getSystemService(PowerManager.class);
        registerScreenAndShutdown();
        bindIgnition();
    }

    void observe(Listener observer) { listener = observer; }
    void unobserve(Listener observer) { if (listener == observer) listener = null; }
    private void send(Event event) { if (listener != null) listener.powerChanged(event); }

    private boolean interactive() { return power == null || power.isInteractive(); }

    private void registerScreenAndShutdown() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SHUTDOWN);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    if (screenOffAt < 0) screenOffAt = SystemClock.elapsedRealtime();
                    send(Event.SCREEN_OFF);
                } else if (Intent.ACTION_SCREEN_ON.equals(action) && interactive() && !shuttingDown) {
                    boolean showWelcome = !ignition.off() && screenOffAt >= 0
                            && SystemClock.elapsedRealtime() - screenOffAt >= 8_000L;
                    screenOffAt = -1;
                    send(showWelcome ? Event.SCREEN_WAKE : Event.SCREEN_ON);
                } else if (Intent.ACTION_SHUTDOWN.equals(action)) {
                    shuttingDown = true;
                    send(Event.SHUTDOWN);
                }
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(receiver, filter);
        } catch (RuntimeException ignored) { /* The dashboard also checks interactivity on resume. */ }
    }

    void configureIgnition() {
        ignition.reset();
        bindIgnition();
    }

    String ignitionStatus() {
        if (ignitionReceiver != null) return "Listening for the configured ACC state. Android controls when the unit shuts down.";
        if (!settings.getString(DashboardActivity.ACC_ACTION, "").isEmpty()) return "ACC signal is not registered. Check the action and sender permission.";
        return "No ACC signal configured. A real Android shutdown notice can also start Good Bye if the dashboard is still visible.";
    }

    @SuppressWarnings("deprecation")
    private void bindIgnition() {
        if (ignitionReceiver != null) {
            try { app.unregisterReceiver(ignitionReceiver); } catch (RuntimeException ignored) { }
            ignitionReceiver = null;
        }
        String action = settings.getString(DashboardActivity.ACC_ACTION, ""), key = settings.getString(DashboardActivity.ACC_EXTRA, "");
        String permission = settings.getString(DashboardActivity.ACC_PERMISSION, "");
        if (!PowerCue.validAction(action) || !PowerCue.validExtra(key) || Intent.ACTION_SHUTDOWN.equals(action)
                || Intent.ACTION_SCREEN_OFF.equals(action) || Intent.ACTION_SCREEN_ON.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)) return;
        if (!permission.isEmpty()) {
            try {
                PermissionInfo info = app.getPackageManager().getPermissionInfo(permission, 0);
                int protection = info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
                if (protection != PermissionInfo.PROTECTION_SIGNATURE && protection != PermissionInfo.PROTECTION_SIGNATURE_OR_SYSTEM) return;
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { return; }
        }
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (shuttingDown || ignitionReceiver != this || intent == null || !action.equals(intent.getAction()) || isInitialStickyBroadcast()) return;
                Boolean on;
                try {
                    Bundle extras = intent.getExtras();
                    on = extras == null ? null : LightSignal.read(extras.get(key));
                } catch (RuntimeException ignored) { return; /* Malformed advisory input is not a power edge. */ }
                PowerCue.Event edge = ignition.update(on);
                if (edge == PowerCue.Event.NONE) return;
                send(edge == PowerCue.Event.WELCOME ? Event.ACC_ON : Event.ACC_OFF);
            }
        };
        try {
            IntentFilter filter = new IntentFilter(action);
            if (!permission.isEmpty()) {
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, permission, main, Context.RECEIVER_EXPORTED);
                else app.registerReceiver(receiver, filter, permission, main);
            } else if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(receiver, filter, "android.permission.DEVICE_POWER", main);
            ignitionReceiver = receiver;
        } catch (RuntimeException ignored) { /* Firmware may not expose a usable signal. */ }
    }
}
