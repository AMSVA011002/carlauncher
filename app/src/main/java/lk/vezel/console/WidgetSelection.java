package lk.vezel.console;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Saved Home layout: built-ins in their original order, then pinned app packages in pin order. */
final class WidgetSelection {
    static final int APP_HEIGHT = 112;
    private static final Pattern PACKAGE = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*");
    static final WidgetSelection DEFAULT = new WidgetSelection(DashboardWidget.DEFAULT, Collections.emptyList());

    final int builtIns;
    final List<String> apps;

    private WidgetSelection(int mask, List<String> packages) {
        builtIns = DashboardWidget.normalize(mask);
        List<String> pinned = new ArrayList<>(DashboardWidget.CAPACITY);
        for (String pkg : packages) {
            if (Integer.bitCount(builtIns) + pinned.size() == DashboardWidget.CAPACITY) break;
            if (validPackage(pkg) && !pinned.contains(pkg)) pinned.add(pkg);
        }
        apps = Collections.unmodifiableList(pinned);
    }

    static WidgetSelection read(int mask, String savedApps) {
        return new WidgetSelection(mask, savedApps.isEmpty() ? Collections.emptyList() : Arrays.asList(savedApps.split("\n")));
    }

    String savedApps() {
        StringBuilder value = new StringBuilder();
        for (String pkg : apps) {
            if (value.length() != 0) value.append('\n');
            value.append(pkg);
        }
        return value.toString();
    }

    int size() { return Integer.bitCount(builtIns) + apps.size(); }

    boolean full() { return size() >= DashboardWidget.CAPACITY; }

    WidgetSelection choose(DashboardWidget card, boolean enabled) {
        if (enabled && full()) return this;
        int next = card.choose(builtIns, enabled);
        return next == builtIns ? this : new WidgetSelection(next, apps);
    }

    WidgetSelection pin(String pkg) {
        if (full() || !validPackage(pkg) || apps.contains(pkg)) return this;
        List<String> next = new ArrayList<>(apps);
        next.add(pkg);
        return new WidgetSelection(builtIns, next);
    }

    WidgetSelection unpin(String pkg) {
        List<String> next = new ArrayList<>(apps);
        return next.remove(pkg) ? new WidgetSelection(builtIns, next) : this;
    }

    WidgetSelection replace(DashboardWidget card, String pkg) {
        if (!card.visible(builtIns) || !validPackage(pkg) || apps.contains(pkg)) return this;
        return choose(card, false).pin(pkg);
    }

    WidgetSelection replace(String oldPkg, String newPkg) {
        int index = apps.indexOf(oldPkg);
        if (index < 0 || !validPackage(newPkg) || apps.contains(newPkg)) return this;
        List<String> next = new ArrayList<>(apps);
        next.set(index, newPkg);
        return new WidgetSelection(builtIns, next);
    }

    void layout(int[] builtInTops, int[] appTops) {
        int top = DashboardWidget.layout(builtIns, builtInTops);
        for (int i = 0; i < appTops.length; i++) {
            appTops[i] = i < apps.size() ? top : -1;
            if (appTops[i] >= 0) top += APP_HEIGHT + DashboardWidget.GAP;
        }
    }

    private static boolean validPackage(String pkg) {
        return pkg != null && pkg.length() <= 255 && PACKAGE.matcher(pkg).matches();
    }
}
