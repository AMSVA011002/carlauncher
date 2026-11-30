package lk.vezel.console;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/** Records Android's real boot event; never starts an activity, changes volume, or plays audio itself. */
public final class StartupBootReceiver extends BroadcastReceiver {
    private static final String PENDING = "startup_boot_pending", AT = "startup_boot_elapsed",
            WALL = "startup_boot_wall", COUNT = "startup_boot_count";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        SharedPreferences prefs = context.getSharedPreferences(DashboardActivity.SETTINGS_NAME, Context.MODE_PRIVATE);
        int count = count(context);
        if (count >= 0 && count == prefs.getInt(COUNT, -1)) return;
        prefs.edit().putBoolean(PENDING, true).putInt(COUNT, count)
                .putLong(AT, SystemClock.elapsedRealtime()).putLong(WALL, System.currentTimeMillis()).apply();
    }

    static long takeRecentBoot(Context context, SharedPreferences prefs, long now) {
        if (!prefs.getBoolean(PENDING, false)) return -1;
        prefs.edit().putBoolean(PENDING, false).apply();
        long at = prefs.getLong(AT, -1);
        return StartupSequence.bootMatches(prefs.getInt(COUNT, -1), count(context), at, now,
                System.currentTimeMillis() - prefs.getLong(WALL, 0L)) ? at : -1;
    }

    private static int count(Context context) {
        if (Build.VERSION.SDK_INT < 24) return -1;
        try { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (RuntimeException unavailable) { return -1; }
    }
}
