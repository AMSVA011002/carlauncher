package lk.vezel.console;

/** The built-in Home cards, in display order. Keep the stored bits stable. */
enum DashboardWidget {
    MUSIC(1, 158, "Music", "Now playing and playback controls"),
    WEATHER(2, 112, "Weather", "Current or saved conditions"),
    COMPASS(4, 123, "Compass", "GPS direction of travel"),
    TRIP(8, 112, "Trip Summary", "Distance, drive time and moving average"),
    GPS(16, 112, "GPS Status", "Location status and setup shortcut");

    static final int CAPACITY = 3;
    static final int DEFAULT = MUSIC.bit | WEATHER.bit | COMPASS.bit;
    static final int GAP = 11;
    private static final int TOP = 91;
    private static final DashboardWidget[] ORDER = values();

    private final int bit;
    final int height;
    final String label, detail;

    DashboardWidget(int bit, int height, String label, String detail) {
        this.bit = bit;
        this.height = height;
        this.label = label;
        this.detail = detail;
    }

    boolean visible(int mask) { return (mask & bit) != 0; }

    int choose(int mask, boolean enabled) {
        mask = normalize(mask);
        if (!enabled) return mask & ~bit;
        return Integer.bitCount(mask) < CAPACITY ? mask | bit : mask;
    }

    static int normalize(int mask) {
        int selected = 0;
        for (DashboardWidget item : ORDER) {
            if (item.visible(mask)) selected |= item.bit;
            if (Integer.bitCount(selected) == CAPACITY) break;
        }
        return selected;
    }

    static int layout(int mask, int[] tops) {
        int next = TOP;
        for (DashboardWidget item : ORDER) {
            int i = item.ordinal();
            tops[i] = item.visible(mask) ? next : -1;
            if (tops[i] >= 0) next += item.height + GAP;
        }
        return next;
    }
}
