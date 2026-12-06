package lk.vezel.console;

import java.util.Arrays;
import java.util.Collections;

public final class DashboardWidgetTest {
    public static void main(String[] args) {
        DashboardWidget[] cards = DashboardWidget.values();
        DashboardWidget music = DashboardWidget.MUSIC, weather = DashboardWidget.WEATHER,
                compass = DashboardWidget.COMPASS, trip = DashboardWidget.TRIP, gps = DashboardWidget.GPS;
        int defaults = DashboardWidget.DEFAULT;
        int[] tops = new int[cards.length];
        DashboardWidget.layout(defaults, tops);
        check(Arrays.equals(tops, new int[]{91, 260, 383, -1, -1}), "original widgets stay in place by default");
        check(trip.choose(defaults, true) == defaults, "an extra widget cannot evict a visible one");
        int swapped = trip.choose(weather.choose(defaults, false), true);
        DashboardWidget.layout(swapped, tops);
        check(Arrays.equals(tops, new int[]{91, -1, 260, 394, -1}), "the compass and trip close the gap left by weather");
        int standalone = gps.choose(0, true);
        DashboardWidget.layout(standalone, tops);
        check(Arrays.equals(tops, new int[]{-1, -1, -1, -1, 91}), "one widget starts at the top");
        check(gps.choose(standalone, false) == 0 && DashboardWidget.normalize(0) == 0, "empty is a valid saved choice");
        check(DashboardWidget.normalize(defaults | (1 << 24)) == defaults, "unknown stored widgets are ignored");
        check(DashboardWidget.normalize(-1) == defaults, "overfull saved choices are trimmed in display order");

        for (int raw = 0; raw < (1 << cards.length); raw++) {
            int shown = DashboardWidget.normalize(raw);
            check(Integer.bitCount(shown) <= DashboardWidget.CAPACITY, "saved choice fits the dashboard");
            check(DashboardWidget.normalize(shown) == shown, "valid choice survives reload");
            DashboardWidget.layout(shown, tops);
            int bottom = 80;
            for (DashboardWidget card : cards) {
                int top = tops[card.ordinal()];
                if (card.visible(shown)) {
                    check(top == bottom + 11, "no empty slots or overlapping cards");
                    bottom = top + card.height;
                } else check(top == -1, "hidden cards have no layout slot");
            }
            check(bottom <= 506, "the cards fit above the shortcut dock");
        }
        int empty = compass.choose(weather.choose(music.choose(defaults, false), false), false);
        DashboardWidget.layout(empty, tops);
        check(Arrays.equals(tops, new int[]{-1, -1, -1, -1, -1}), "removing all defaults clears every slot");
        testAppWidgets(tops);
        System.out.println("Dashboard widget defaults, installed app pinning, explicit replacement, saved choices and layout passed.");
    }

    private static void testAppWidgets(int[] tops) {
        String maps = "com.example.maps", radio = "com.vendor.oem_radio", player = "org.example.player", tv = "com.example.TV";
        WidgetSelection previous = WidgetSelection.read(DashboardWidget.DEFAULT, "");
        check(previous.full() && previous.apps.isEmpty(), "existing built-in settings migrate without pinning any apps");
        check(previous.pin(maps) == previous, "pinning on full Home does not evict a card silently");
        WidgetSelection pinned = previous.replace(DashboardWidget.WEATHER, maps);
        check(pinned.full() && pinned.apps.equals(Collections.singletonList(maps)), "explicitly replace the chosen card");
        check(!DashboardWidget.WEATHER.visible(pinned.builtIns) && DashboardWidget.MUSIC.visible(pinned.builtIns), "other built-ins remain selected");
        check(pinned.replace(DashboardWidget.TRIP, radio) == pinned, "a hidden card cannot be replaced");
        check(pinned.replace(DashboardWidget.MUSIC, maps) == pinned, "duplicates cannot displace a visible card");
        check(pinned.replace(DashboardWidget.MUSIC, "not/an/app") == pinned, "invalid app cannot displace a card");
        check(pinned.choose(DashboardWidget.WEATHER, true) == pinned, "app cards count toward the same capacity");
        int[] appTops = new int[DashboardWidget.CAPACITY];
        pinned.layout(tops, appTops);
        check(Arrays.equals(tops, new int[]{91, -1, 260, -1, -1}), "built-ins keep their order after pinning");
        check(Arrays.equals(appTops, new int[]{394, -1, -1}), "the app fills the remaining slot");

        WidgetSelection allApps = WidgetSelection.read(0, "").pin(maps).pin(radio).pin(player);
        check(allApps.full() && allApps.builtIns == 0, "all slots may be app cards");
        check(allApps.replace(radio, tv).apps.equals(Arrays.asList(maps, tv, player)), "replacing a pin keeps its position");
        check(allApps.replace("com.example.absent", tv) == allApps, "unknown old app is not a replacement target");
        check(allApps.unpin(radio).apps.equals(Arrays.asList(maps, player)), "remove just one pinned app");
        check(WidgetSelection.read(0, allApps.savedApps()).apps.equals(allApps.apps), "pin order persists");
        check(WidgetSelection.read(0, maps + "\ninvalid/entry\n" + maps + "\n" + radio + "\n" + tv + "\n" + player)
                .apps.equals(Arrays.asList(maps, radio, tv)), "malformed, duplicate and excess pins are ignored");

        for (int mask = 0; mask < 32; mask++) {
            WidgetSelection selection = WidgetSelection.read(mask, allApps.savedApps());
            selection.layout(tops, appTops);
            check(selection.full(), "built-ins and apps share the three slots");
            int bottom = 80;
            for (DashboardWidget card : DashboardWidget.values()) {
                int top = tops[card.ordinal()];
                if (top < 0) continue;
                check(top == bottom + DashboardWidget.GAP, "built-in cards remain packed");
                bottom = top + card.height;
            }
            for (int i = 0; i < appTops.length; i++) {
                if (i < selection.apps.size()) {
                    check(appTops[i] == bottom + DashboardWidget.GAP, "pinned app is in the next free slot");
                    bottom = appTops[i] + WidgetSelection.APP_HEIGHT;
                } else check(appTops[i] == -1, "unused app slots have no layout");
            }
            check(bottom <= 506, "mixed widget combinations fit above the dock");
        }
        check(WidgetSelection.DEFAULT.apps.isEmpty(), "restoring defaults clears pins");
    }

    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); }
}
