package lk.vezel.console;

public final class DashboardGlassTest {
    public static void main(String[] args) {
        checkDayBackdrop();
        // Day's light ink needs contrast on white; Night's dark ink needs it on the darkest backdrop.
        checkSkin(false, ConsolePalette.GLASS_DAY_TOP, ConsolePalette.GLASS_DAY_BOTTOM,
                ConsolePalette.HOME_DAY_TINT, 0xffffffff);
        checkSkin(true, ConsolePalette.GLASS_NIGHT_TOP, ConsolePalette.GLASS_NIGHT_BOTTOM,
                ConsolePalette.NIGHT.base, 0xffd5c9c7, 0xffedb478);
        System.out.println("Frosted #ceddf2 Day backdrop and all Home glass cards retain readable labels.");
    }

    private static void checkDayBackdrop() {
        int blue = ConsolePalette.HOME_DAY_TINT;
        check(blue == 0xffceddf2, "Day Home uses the exact blue base");
        check(ConsolePalette.DAY.base != blue, "the shared Day palette is unchanged");
        int sheen = composite(ConsolePalette.HOME_DAY_SHEEN, blue);
        for (int wash : new int[]{ConsolePalette.HOME_DAY_MAP, ConsolePalette.HOME_DAY_TAG}) {
            check(composite(wash, blue) == blue, "the glass keeps the exact base hue away from the highlight");
            check((wash >>> 24) > 0 && luminance(composite(wash, sheen)) > luminance(blue),
                    "the map and location tag transmit the backdrop sheen");
        }
        check(contrast(ConsolePalette.HOME_DAY_MAP_INK, blue) >= 4.5, "road label contrast on the base and halo");
        int tagOverRoad = composite(ConsolePalette.HOME_DAY_TAG, 0xffd99e5e);
        check(contrast(ConsolePalette.HOME_DAY_TAG_INK, tagOverRoad) >= 4.5, "small location text over a main road");
        check(contrast(ConsolePalette.DAY.ink, tagOverRoad) >= 4.5, "location and coordinate contrast");
    }

    private static void checkSkin(boolean night, int top, int bottom, int... backings) {
        ConsolePalette glass = ConsolePalette.glassForNight(night), regular = ConsolePalette.forNight(night);
        check(glass != regular && glass.base == regular.base, "glass does not replace the app or map palette");
        check((glass.panel >>> 24) <= 64 && (glass.inset >>> 24) <= 64, "nested controls stay lightly tinted");
        check(contrast(glass.warning, glass.warningBg) >= 4.5, "speed warning chip contrast");
        for (int tint : new int[]{top, bottom}) {
            int alpha = tint >>> 24;
            check(alpha > 0 && alpha <= (night ? 147 : 170), "glass admits at least 1/3 of the Day backdrop or 42% in Night");
            if (night) check((tint & 0xffffff) == 0xceddf2, "both Night glass stops use the requested blue");
            for (int backing : backings) {
                int surface = composite(tint, backing);
                check(contrast(glass.ink, surface) >= 4.5, "primary text contrast");
                check(contrast(glass.muted, surface) >= 4.5, "small secondary text contrast");
                check(contrast(glass.accent, surface) >= 4.5, "accent and focus contrast");
                check(contrast(glass.muted, composite(glass.inset, surface)) >= 4.5, "secondary labels on inset controls");
                check(contrast(glass.accent, composite(glass.panel, surface)) >= 4.5, "header control contrast");
                int active = composite(glass.selected, surface);
                check(contrast(glass.selectedInk, active) >= 4.5, "active text contrast");
                check(contrast(glass.accent, active) >= 4.5, "active theme contrast");
                check(contrast(glass.good, composite(glass.goodBg, surface)) >= 4.5, "GPS and light status contrast");
                check(contrast(glass.warning, surface) >= 3, "large digital speed warning contrast");
            }
        }
    }

    private static int composite(int foreground, int background) {
        double alpha = (foreground >>> 24) / 255d;
        int out = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int f = (foreground >>> shift) & 255, b = (background >>> shift) & 255;
            out |= (int) Math.round(alpha * f + (1 - alpha) * b) << shift;
        }
        return out;
    }

    private static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
    }

    private static double luminance(int color) {
        return .2126 * linear((color >>> 16) & 255) + .7152 * linear((color >>> 8) & 255) + .0722 * linear(color & 255);
    }

    private static double linear(int value) {
        double s = value / 255d;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }

    private static void check(boolean pass, String label) {
        if (!pass) throw new AssertionError(label);
    }
}
