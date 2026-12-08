package lk.vezel.console;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** Keeps only a pending or currently playing startup announcement alive across app switching. */
public final class StartupAnnouncementService extends Service {
    private static final String CHANNEL = "startup_announcement";
    private static final int NOTIFICATION = 42;
    private boolean foreground;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!foreground) {
            try {
                Notification notification = notification();
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else startForeground(NOTIFICATION, notification);
                foreground = true;
            } catch (RuntimeException unavailable) {
                Log.w("VezelStartup", "Startup playback foreground notification unavailable", unavailable);
            }
        }
        // Always try promotion first: the screen can turn off before onStartCommand is delivered.
        StartupVoice.get(this).foregroundStarted(this, foreground);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        StartupVoice.get(this).foregroundStopped(this);
        if (foreground) stopForeground(true);
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private Notification notification() {
        String label = getString(R.string.startup_announcement_title);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, label, NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
            builder = new Notification.Builder(this, CHANNEL);
        } else builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        return builder.setSmallIcon(R.drawable.ic_compass).setContentTitle(label)
                .setContentText(getString(R.string.app_name)).setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).build();
    }
}
