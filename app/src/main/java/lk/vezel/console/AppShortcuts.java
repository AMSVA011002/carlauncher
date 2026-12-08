package lk.vezel.console;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AppShortcuts {
    static final class Entry {
        final String name, pkg, category;
        final ResolveInfo activity;
        final ComponentName component;
        final int bluetoothScore;
        Entry(String name, ResolveInfo info, String category, boolean bluetooth) {
            this.name = name;
            this.category = category;
            pkg = info.activityInfo.packageName;
            activity = info;
            component = new ComponentName(pkg, info.activityInfo.name);
            int flags = info.activityInfo.applicationInfo.flags;
            bluetoothScore = bluetooth ? BluetoothAudioMatch.score(name, component.getClassName(),
                    (flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) : 0;
        }
        Drawable icon(PackageManager manager) {
            try { return activity.loadIcon(manager); } catch (RuntimeException ignored) { return null; }
        }
    }

    private final Activity activity;
    private final PackageManager manager;

    AppShortcuts(Activity activity) { this.activity = activity; manager = activity.getPackageManager(); }

    // System settings and permission screens keep their own Android task behavior.
    boolean startExternal(Intent intent) { return startSeparate(intent, Intent.FLAG_ACTIVITY_NEW_TASK); }

    private boolean startSeparate(Intent intent, int flags) {
        if (intent == null) return false;
        // Never clear or reset another app's task on launch.
        try { activity.startActivity(new Intent(intent).setFlags(flags)); return true; }
        catch (RuntimeException ignored) { return false; }
    }

    private int shortcutFlags() {
        return Intent.FLAG_ACTIVITY_NEW_TASK | (home() ? Intent.FLAG_ACTIVITY_TASK_ON_HOME : 0);
    }

    boolean launchShortcut(Intent intent) {
        if (intent == null) return false;
        int flags = shortcutFlags();
        ActivityInfo target = null;
        try { target = intent.resolveActivityInfo(manager, 0); }
        catch (RuntimeException ignored) { /* Try a normal Android launch if firmware limits component lookups. */ }
        if (target != null && activity.getPackageName().equals(target.packageName)) return false;
        if (supportsShortcutTask(target)) {
            ComponentName component = new ComponentName(target.packageName, target.name);
            if (ShortcutTaskActivity.open(activity, intent, component, flags)) return true;
        }
        return startSeparate(intent, flags);
    }

    private static boolean supportsShortcutTask(ActivityInfo target) {
        // A resolver or an app that requires its own task must keep its normal Android launch.
        return target != null && target.exported && !"android".equals(target.packageName)
                && (target.launchMode == ActivityInfo.LAUNCH_MULTIPLE || target.launchMode == ActivityInfo.LAUNCH_SINGLE_TOP)
                && (target.documentLaunchMode == ActivityInfo.DOCUMENT_LAUNCH_NONE
                        || target.documentLaunchMode == ActivityInfo.DOCUMENT_LAUNCH_NEVER);
    }

    boolean launch(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(activity.getPackageName())) return false;
        try {
            Intent intent = manager.getLaunchIntentForPackage(pkg);
            if (intent == null) intent = manager.getLeanbackLaunchIntentForPackage(pkg);
            return launchShortcut(intent);
        } catch (RuntimeException ignored) { return false; }
    }

    boolean launch(Entry entry) { return launchActivity(entry.component, entry.category) || launch(entry.pkg); }

    boolean launchWithAndroid(Entry entry) {
        return startSeparate(entryIntent(entry.component, entry.category), shortcutFlags());
    }

    private boolean launchActivity(ComponentName component, String category) {
        return launchShortcut(entryIntent(component, category));
    }

    private Intent entryIntent(ComponentName component, String category) {
        if (component == null || component.getPackageName().equals(activity.getPackageName())) return null;
        Intent intent = new Intent(Intent.ACTION_MAIN).setComponent(component);
        if (category != null) intent.addCategory(category);
        return intent;
    }

    boolean launchBluetooth(String assigned) {
        if (!assigned.isEmpty()) return launchActivity(ComponentName.unflattenFromString(assigned), null);
        List<Entry> choices = bluetoothChoices();
        if (choices.isEmpty()) return false;
        Entry best = choices.get(0);
        int score = best.bluetoothScore;
        // Let the driver pick if no strong match exists or if the top score is tied.
        return score > 0 && (choices.size() == 1 || choices.get(1).bluetoothScore < score)
                && launchActivity(best.component, best.category);
    }

    String bluetoothLabel(String assigned) {
        if (assigned.isEmpty()) return "Auto-detect";
        try {
            ComponentName component = ComponentName.unflattenFromString(assigned);
            if (component != null) return manager.getActivityInfo(component, 0).loadLabel(manager).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
        return "App unavailable";
    }

    boolean home() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager role = activity.getSystemService(RoleManager.class);
                if (role != null && role.isRoleAvailable(RoleManager.ROLE_HOME)) return role.isRoleHeld(RoleManager.ROLE_HOME);
            } catch (RuntimeException ignored) { /* Fall back to the default Home intent on vendor builds. */ }
        }
        try {
            ResolveInfo resolved = manager.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            return resolved != null && resolved.activityInfo != null && activity.getPackageName().equals(resolved.activityInfo.packageName);
        } catch (RuntimeException ignored) { return false; }
    }

    String label(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "Not assigned";
        try { return manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString(); }
        catch (Exception ignored) { return "App unavailable"; }
    }

    List<Entry> list() { return list(false); }
    List<Entry> bluetoothChoices() { return list(true); }

    // Look up only the pinned package, not the entire app drawer, when Home resumes.
    Entry findLaunchable(String pkg) {
        Map<String, Entry> found = new LinkedHashMap<>(1);
        collect(found, Intent.CATEGORY_LAUNCHER, false, pkg);
        if (!found.containsKey(pkg)) collect(found, Intent.CATEGORY_LEANBACK_LAUNCHER, false, pkg);
        return found.get(pkg);
    }

    private List<Entry> list(boolean bluetooth) {
        Map<String, Entry> found = new LinkedHashMap<>();
        collect(found, Intent.CATEGORY_LAUNCHER, bluetooth, null);
        collect(found, Intent.CATEGORY_LEANBACK_LAUNCHER, bluetooth, null);
        List<Entry> result = new ArrayList<>(found.values());
        Collator comparator = Collator.getInstance();
        result.sort((a, b) -> {
            int byMatch = bluetooth ? Integer.compare(b.bluetoothScore, a.bluetoothScore) : 0;
            return byMatch != 0 ? byMatch : comparator.compare(a.name, b.name);
        });
        return result;
    }

    private void collect(Map<String, Entry> result, String category, boolean byComponent, String onlyPackage) {
        try {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(onlyPackage);
            for (ResolveInfo info : manager.queryIntentActivities(query, 0)) {
                if (info.activityInfo == null || info.activityInfo.applicationInfo == null || !info.activityInfo.exported) continue;
                String pkg = info.activityInfo.packageName;
                String key = byComponent ? new ComponentName(pkg, info.activityInfo.name).flattenToString() : pkg;
                if (result.containsKey(key) || pkg.equals(activity.getPackageName())) continue;
                CharSequence label = null;
                try { label = info.loadLabel(manager); } catch (RuntimeException ignored) { /* Use the package label below. */ }
                result.put(key, new Entry(label == null || label.length() == 0 ? pkg : label.toString(), info, category, byComponent));
            }
        } catch (RuntimeException ignored) { /* Firmware may only expose a limited package list. */ }
    }
}
