package lk.vezel.console;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** A private task root under a shortcut's screens, never under the actual Home dashboard. */
public final class ShortcutTaskActivity extends Activity {
    private static final String TARGET = "target", RETURNED = "returned";
    private static final int OPEN_APP = 1;
    private boolean returned;

    static boolean open(Activity caller, Intent target, ComponentName component, int taskFlags) {
        Intent root = new Intent(caller, ShortcutTaskActivity.class)
                .setData(Uri.fromParts("vezel-shortcut", component.flattenToString(), null))
                .putExtra(TARGET, new Intent(target).setFlags(0))
                .setFlags(taskFlags | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            ActivityManager tasks = caller.getSystemService(ActivityManager.class);
            if (tasks == null) return false;
            for (ActivityManager.AppTask task : tasks.getAppTasks()) {
                try {
                    ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                    if (info != null && info.numActivities > 1 && root.filterEquals(info.baseIntent)) {
                        // Home left this stack alone. Show it without launching another app instance.
                        task.moveToFront();
                        return true;
                    }
                } catch (IllegalArgumentException removed) { /* It was closed while reading Recents. */ }
            }
            caller.startActivity(root);
            return true;
        } catch (RuntimeException unavailable) {
            return false; // Firmware without app-task support may use the normal Android launch instead.
        }
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            returned = saved.getBoolean(RETURNED);
            return; // Android restores the app's screens and the pending result, not a second launch.
        }
        Intent target = target();
        if (target == null || !isTaskRoot()) { finish(); return; }
        try {
            // No NEW_TASK here: the app's entry screen should not be the root that Android 12+
            // can minimize on Back. Launching for a result also avoids drawing this interstitial.
            startActivityForResult(target, OPEN_APP);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "This app could not be opened. Try its Android launch in Apps.", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @SuppressWarnings("deprecation") // Typed parcelable extras are available starting on Android 13.
    private Intent target() {
        return Build.VERSION.SDK_INT >= 33 ? getIntent().getParcelableExtra(TARGET, Intent.class)
                : getIntent().getParcelableExtra(TARGET);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != OPEN_APP) return;
        returned = true;
        if (hasWindowFocus()) finish();
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        // A Home press only backgrounds the task; it does not send a result. If an app forwards to
        // another screen, wait until this root is back on top before removing our own activity.
        if (returned) finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(RETURNED, returned);
    }
}
