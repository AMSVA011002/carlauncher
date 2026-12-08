package lk.vezel.console;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import java.io.IOException;
import java.io.InputStream;

import lk.vezel.console.nav.LankaMap;

/** Fixed head-unit design coordinates, scaled uniformly. Real focusable Views sit over the artwork. */
final class DashboardView extends ViewGroup {
    static final int W = 1024, H = 600;
    static final int STARTUP = 1, WEATHER = 2, NIGHT = 3, GPS = 4, LIMIT = 5, LAMPS = 7,
            MEDIA = 8, PREVIOUS = 9, PLAY = 10, NEXT = 11, BT_AUDIO = 12, MUSIC = 13,
            PHONE = 14, RADIO = 15, SETTINGS = 16, APPS = 17, READ_SPEED = 18, READ_CLOCK = 19, SETUP = 20, MAPS = 22,
            HOME = 23, TRIPS = 24, FIND = 25, WEATHER_CARD = 26, TOP_SETTINGS = 27, TRIP_CARD = 29, GPS_CARD = 30;
    static final int APP_CARD_FIRST = 31, HOME_LOCATE = APP_CARD_FIRST + DashboardWidget.CAPACITY,
            HOME_LOCATION_CLOSE = HOME_LOCATE + 1;
    private static final int READ_VEHICLE = 21, READ_COMPASS = 28;
    private static final String[] SHORTCUTS = {"Home", "Maps", "Trips", "Music", "Radio", "BT Audio", "Phone", "Apps", "Settings"};
    private static final int[] SHORTCUT_ACTIONS = {HOME, MAPS, TRIPS, MUSIC, RADIO, BT_AUDIO, PHONE, APPS, SETTINGS};
    private static final int[] SHORTCUT_ICONS = {R.drawable.ic_home, R.drawable.ic_navigation, R.drawable.ic_trip,
            R.drawable.ic_music, R.drawable.ic_radio, R.drawable.ic_bluetooth, R.drawable.ic_phone,
            R.drawable.ic_apps, R.drawable.ic_settings};
    private static final float DOCK_TOP = 526, DOCK_BOTTOM = 586, DOCK_MID = (DOCK_TOP + DOCK_BOTTOM) / 2;
    private static final float DOCK_STEP = 108.5f, DOCK_TOUCH = 104.5f;
    private static final DashboardWidget[] WIDGETS = DashboardWidget.values();
    private static final int LOC_LEFT = 275, LOC_TOP = 445, LOC_RIGHT = 467, LOC_BOTTOM = 490,
            LOC_OPEN_TOP = 405, LOC_OPEN_RIGHT = 561, LOC_CLOSE_SIZE = 44;

    static final class Data {
        boolean night, lamps, over, dialGauge, speedAlert = true, playing, setupNeeded = true;
        int speed = -1, limit = 60, heading = -1, themeMode, weatherIcon = R.drawable.ic_weather;
        String clock = "--:--", period = "", date = "", trip = "0.0", drive = "00:00", average = "—";
        String gps = "AWAITING GPS", temperature = "—", place = "Weather", weatherCondition = "", registration = "";
        String track = "No media playing", artist = "Tap to set up media";
        Bitmap art;
    }

    interface Actions { void call(int action); }

    final Data data = new Data();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface basic = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface mono = Typeface.create("monospace", Typeface.NORMAL);
    private final Typeface instrument;
    private final SparseArray<Drawable> icons = new SparseArray<>();
    private final SparseArray<Shader> dayGlass = new SparseArray<>(9), nightGlass = new SparseArray<>(9);
    private final SparseArray<Target> hit = new SparseArray<>();
    private final int[] widgetTops = new int[WIDGETS.length], appTops = new int[DashboardWidget.CAPACITY];
    private final String[] appNames = new String[DashboardWidget.CAPACITY];
    private final Bitmap[] appLogos = new Bitmap[DashboardWidget.CAPACITY];
    private WidgetSelection widgets;
    private final RectF box = new RectF();
    private static final float DIAL_X = 156f, DIAL_Y = 247f;
    private final RectF dialFace = new RectF(42, 133, 270, 361), dialArc = new RectF(58, 149, 254, 345);
    private final Path stage = roundedPath(DashboardCamera.LEFT, DashboardCamera.TOP, DashboardCamera.RIGHT, DashboardCamera.BOTTOM, 18),
            cover = roundedPath(793, 36, 840, 83, 8);
    private final Path needle = new Path();
    private final Path northArrow = polygon(0, -6, 5, 5, 0, 2.5f, -5, 5);
    private final Path compassMinor = compassTicks(false), compassMajor = compassTicks(true),
            compassTail = polygon(0, 15, -5.5f, 6, 0, 3, 5.5f, 6),
            compassForward = polygon(0, -17.5f, 7, 7, 0, 3, -7, 7),
            compassFacet = polygon(0, -17.5f, 0, 3, -7, 7);
    private final DashboardMap homeMap;
    private final DashboardLocation homeLocation;
    private final RectF locationBox = new RectF(LOC_LEFT, LOC_TOP, LOC_RIGHT, LOC_BOTTOM);
    private String locationStatus = "", locationTitle = "", locationHint = "", locationNumbers = "";
    private final Shader dayBackdrop = gradient(20, 0, W * .72f, H * .70f, ConsolePalette.HOME_DAY_SHEEN, 0x00ffffff),
            dayLocateSheen = gradient(0, 0, 0, 32, ConsolePalette.HOME_DAY_SHEEN, 0x00ffffff),
            nightBackdrop = gradient(20, 0, W, H, 0xff19151f, 0xff101118),
            buttonFill = gradient(864, 100, 908, 144, 0xffffcfaa, 0xffe29863),
            markFill = gradient(20, 12, 63, 55, 0xff412c27, 0xff22191e),
            dialDayArc = gradient(58, 345, 254, 149, 0xff2777aa, 0xff0197ba),
            dialNightArc = gradient(58, 345, 254, 149, 0xff428dea, 0xff72ecff),
            dayNeedle = gradient(0, -3.5f, 0, 3.5f, 0xffee6947, 0xffa52224),
            nightNeedle = gradient(0, -3.5f, 0, 3.5f, 0xffffa15a, 0xffee3628);
    private final Drawable badge;
    private final PowerScreen powerScreen;
    private boolean starting, gaugeNight;
    private String photoAsset;
    private int photoSample;
    private Bitmap photo, gauge;
    private float scale = 1, offsetX, offsetY;

    DashboardView(Context context, Actions actions, DashboardLocation homeLocation) {
        super(context);
        this.homeLocation = homeLocation;
        setWillNotDraw(false);
        setClipChildren(false);
        Typeface font;
        try { font = Typeface.createFromAsset(context.getAssets(), "fonts/instrument.ttf"); }
        catch (RuntimeException ignored) { font = bold; }
        instrument = font;
        homeMap = new DashboardMap(context, homeLocation.camera);
        badge = context.getDrawable(R.drawable.honda_badge);
        needle.moveTo(-17, -2.7f);
        needle.lineTo(73, -1.7f);
        needle.lineTo(83, 0);
        needle.lineTo(73, 1.7f);
        needle.lineTo(-17, 3.6f);
        needle.close();
        target(STARTUP, 18, 9, 66, 59, "Replay Honda startup", actions);
        target(READ_CLOCK, 70, 9, 185, 59, "Clock", null);
        target(SETUP, 625, 11, 690, 57, "Complete launcher setup", actions);
        target(WEATHER, 696, 11, 774, 57, "Weather", actions);
        target(GPS, 775, 11, 864, 57, "Set up GPS", actions);
        target(NIGHT, 868, 11, 952, 58, "Display mode", actions);
        target(TOP_SETTINGS, 960, 11, 1004, 58, "Drive settings", actions);
        target(READ_SPEED, 44, 160, 250, 271, "GPS speed", null);
        target(LIMIT, 44, 272, 250, 311, "Set speed alert", actions);
        target(READ_VEHICLE, 44, 311, 250, 417, "Honda Vezel Hybrid RU3 in Wine Red", null);
        target(LAMPS, 180, 414, 250, 458, "Car lights in the photo", actions);
        target(FIND, 275, 93, 533, 146, "Where to? Find a Sri Lanka destination", actions);
        target(HOME_LOCATE, LOC_LEFT, LOC_TOP, LOC_RIGHT, LOC_BOTTOM, "Center map on GPS and show location details", actions);
        target(HOME_LOCATION_CLOSE, LOC_OPEN_RIGHT - LOC_CLOSE_SIZE, LOC_OPEN_TOP, LOC_OPEN_RIGHT,
                LOC_OPEN_TOP + LOC_CLOSE_SIZE, "Hide location details", actions);
        target(DashboardWidget.MUSIC, MEDIA, 793, 32, 979, 90, "Music information", actions);
        target(DashboardWidget.MUSIC, PREVIOUS, 793, 100, 837, 144, "Previous track", actions);
        target(DashboardWidget.MUSIC, PLAY, 864, 100, 908, 144, "Play", actions);
        target(DashboardWidget.MUSIC, NEXT, 936, 100, 980, 144, "Next track", actions);
        target(DashboardWidget.WEATHER, WEATHER_CARD, 780, 0, 992, DashboardWidget.WEATHER.height, "Weather conditions", actions);
        target(DashboardWidget.COMPASS, READ_COMPASS, 780, 0, 992, DashboardWidget.COMPASS.height, "Compass, waiting for GPS course", null);
        target(DashboardWidget.TRIP, TRIP_CARD, 780, 0, 992, DashboardWidget.TRIP.height, "Trip summary", actions);
        target(DashboardWidget.GPS, GPS_CARD, 780, 0, 992, DashboardWidget.GPS.height, "GPS status and setup", actions);
        for (int i = 0; i < appTops.length; i++) {
            target(null, i, APP_CARD_FIRST + i, 780, 0, 992, WidgetSelection.APP_HEIGHT, "App shortcut", actions);
        }
        for (int i = 0; i < SHORTCUTS.length; i++) {
            float left = 24 + i * DOCK_STEP;
            target(SHORTCUT_ACTIONS[i], left, DOCK_TOP + 4, left + DOCK_TOUCH, DOCK_BOTTOM - 4, SHORTCUTS[i], actions);
        }
        powerScreen = new PowerScreen(context);
        powerScreen.setVisibility(GONE);
        addView(powerScreen);
        setWidgets(WidgetSelection.DEFAULT, new AppShortcuts.Entry[0]);
    }

    void setWidgets(WidgetSelection selection, AppShortcuts.Entry[] entries) {
        widgets = selection;
        widgets.layout(widgetTops, appTops);
        for (int i = 0; i < appTops.length; i++) {
            AppShortcuts.Entry app = i < widgets.apps.size() ? entries[i] : null;
            appNames[i] = app == null ? null : app.name.replace('\n', ' ').replace('\r', ' ');
            appLogos[i] = app == null ? null : renderAppIcon(app);
            if (i < widgets.apps.size()) {
                hit.get(APP_CARD_FIRST + i).description(app == null
                        ? widgets.apps.get(i) + " unavailable. Manage widgets" : "Open " + appNames[i]);
            }
        }
        updateTargets();
        requestLayout();
        invalidate();
    }

    private Bitmap renderAppIcon(AppShortcuts.Entry app) {
        Drawable icon = app.icon(getContext().getPackageManager());
        if (icon == null) return null;
        try {
            // Rasterize once when the card set changes, not on each GPS or media redraw.
            final int edge = 56;
            Bitmap bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888);
            int w = icon.getIntrinsicWidth(), h = icon.getIntrinsicHeight();
            float fit = w > 0 && h > 0 ? edge / (float) Math.max(w, h) : 0;
            int width = fit > 0 ? Math.max(1, Math.round(w * fit)) : edge;
            int height = fit > 0 ? Math.max(1, Math.round(h * fit)) : edge;
            int x = (edge - width) / 2, y = (edge - height) / 2;
            icon.setBounds(x, y, x + width, y + height);
            icon.draw(new Canvas(bitmap));
            return bitmap;
        } catch (RuntimeException unavailable) { return null; }
    }

    private void target(int key, float l, float t, float r, float b, String name, Actions actions) {
        target(null, key, l, t, r, b, name, actions);
    }

    // Widget target Y coordinates are local to the card, so hits move with the artwork.
    private void target(DashboardWidget widget, int key, float l, float t, float r, float b, String name, Actions actions) {
        target(widget, -1, key, l, t, r, b, name, actions);
    }

    private void target(DashboardWidget widget, int appSlot, int key, float l, float t, float r, float b, String name, Actions actions) {
        Target view = new Target(getContext(), new RectF(l, t, r, b), widget, appSlot);
        view.description(name);
        if (actions != null) {
            view.setOnClickListener(v -> actions.call(key));
            view.setFocusable(true);
        }
        hit.put(key, view);
        addView(view);
    }

    void refresh() {
        refreshLocation();
        if (!starting) {
            hit.get(SETUP).setVisibility(data.setupNeeded ? VISIBLE : INVISIBLE);
            hit.get(READ_SPEED).description((data.speed < 0 ? "GPS speed unavailable" : data.speed + " kilometres per hour")
                    + ", trip " + data.trip + " kilometres, drive time " + data.drive
                    + (data.over ? ", speed limit reached" : ""));
            hit.get(READ_COMPASS).description(data.heading < 0 ? "Compass, waiting for GPS course"
                    : "Compass, GPS course " + TripMeter.compassName(data.heading) + ", " + data.heading + " degrees");
            hit.get(READ_CLOCK).description(data.clock + " " + data.period + ", " + data.date);
            hit.get(GPS).description(data.gps + ", GPS settings");
            hit.get(GPS_CARD).description(gpsState() + ", GPS status and setup");
            hit.get(TRIP_CARD).description("Trip summary: " + data.trip + " kilometres, drive time " + data.drive);
            hit.get(NIGHT).description("Display " + themeName(data.themeMode) + ". Switch to " + themeName((data.themeMode + 1) % 3));
            hit.get(LAMPS).description(data.lamps ? "Car lights shown on. Tap to show off" : "Car lights shown off. Tap to show on");
            String weather = "Weather: " + data.temperature + " " + data.place + " " + data.weatherCondition;
            hit.get(WEATHER).description(weather); hit.get(WEATHER_CARD).description(weather);
            hit.get(LIMIT).description(data.speedAlert ? "Speed alert: " + data.limit + " kilometres per hour" : "Speed alert off. Tap for settings");
            hit.get(PLAY).description(data.playing ? "Pause" : "Play");
            hit.get(MEDIA).description(data.track + ", " + data.artist);
            hit.get(READ_VEHICLE).description("Honda Vezel Hybrid RU3 in Wine Red" +
                    (data.registration.isEmpty() ? "" : ", registration " + data.registration));
        }
        invalidate();
    }

    private static String themeName(int mode) { return mode == 1 ? "NIGHT" : mode == 2 ? "DAY" : "AUTO"; }

    private void refreshLocation() {
        boolean expanded = homeLocation.expanded(), live = homeMap.hasFix();
        Target locate = hit.get(HOME_LOCATE);
        float top = expanded ? LOC_OPEN_TOP : LOC_TOP;
        if (locationBox.top != top) {
            locationBox.set(LOC_LEFT, top, expanded ? LOC_OPEN_RIGHT : LOC_RIGHT, LOC_BOTTOM);
            locate.area.set(locationBox);
            if (expanded) locate.area.right -= LOC_CLOSE_SIZE;
            boolean focusLocate = !expanded && hit.get(HOME_LOCATION_CLOSE).isFocused();
            updateTargets();
            if (focusLocate) locate.requestFocus();
            requestLayout();
        }
        locationHint = locationNumbers = "";
        if (live && expanded) {
            String road = homeLocation.road(), locality = homeLocation.locality();
            locationStatus = "LIVE GPS · LOCATION";
            locationTitle = !road.isEmpty() ? "Near " + road : !locality.isEmpty() ? "Near " + locality : "Current location";
            if (!homeMap.inCoverage()) locationHint = "Outside Sri Lanka map coverage";
            else if (!homeMap.savedRoads()) locationHint = "Saved map unavailable";
            else if (!road.isEmpty() && !locality.isEmpty()) locationHint = "Nearby area: " + locality;
            else if (!road.isEmpty() || !locality.isEmpty()) locationHint = "From saved map";
            else locationHint = homeLocation.lookupPoint() != null ? "Looking up nearby map names…" : "No nearby name in saved map";
            locationNumbers = homeLocation.coordinates() + "  ·  ±" + homeLocation.accuracy() + " m";
        } else if (live) {
            locationStatus = homeMap.savedRoads() ? "LIVE GPS · SAVED MAP"
                    : homeMap.inCoverage() ? "LIVE GPS · ADD MAP" : "GPS · OUTSIDE SRI LANKA";
            locationTitle = homeLocation.coordinates();
        } else if (expanded) {
            locationStatus = !homeMap.followView() && homeMap.sampleReady() ? "MAP SAMPLE · NO LIVE GPS" : "NO LIVE GPS";
            switch (data.gps) {
                case "ENABLE GPS":
                    locationTitle = "Precise location is off";
                    locationHint = "Tap GPS above to allow it.";
                    break;
                case "GPS OFF":
                    locationTitle = "Android location is off";
                    locationHint = "Tap GPS above to turn it on.";
                    break;
                case "GPS PAUSED":
                    locationTitle = "GPS is unavailable";
                    locationHint = "Tap GPS above to check setup.";
                    break;
                default:
                    locationTitle = "Waiting for a GPS fix";
                    locationHint = "Centers when a precise fix arrives.";
                    break;
            }
        } else if (homeMap.followView()) {
            locationStatus = "NO LIVE GPS";
            locationTitle = homeMap.savedRoads() ? "Last map view" : "Waiting for GPS";
        } else {
            locationStatus = homeMap.sampleReady() ? "LOCAL MAP SAMPLE" : "OFFLINE MAP";
            locationTitle = homeMap.sampleReady() ? "Katubedda, Moratuwa" : "Open Maps to get started";
        }
        locate.description("Center map on GPS and show location details. " + locationStatus + ". " + locationTitle
                + (locationHint.isEmpty() ? "" : ". " + locationHint)
                + (locationNumbers.isEmpty() ? "" : ". " + homeLocation.coordinates()
                        + ", GPS accuracy within about " + homeLocation.accuracy() + " metres"));
    }

    void savedMap(LankaMap map) { homeMap.map(map); invalidate(); }
    void clearHomeMap() { homeMap.map(null); homeLocation.clear(); refreshLocation(); invalidate(); }

    private void updateTargets() {
        for (int i = 0; i < hit.size(); i++) {
            Target view = hit.valueAt(i);
            int action = hit.keyAt(i);
            boolean visible = !starting && (action != SETUP || data.setupNeeded)
                    && (action != HOME_LOCATION_CLOSE || homeLocation.expanded()) && view.cardTop() >= 0;
            view.setVisibility(visible ? VISIBLE : INVISIBLE);
        }
    }

    void showPowerScreen(boolean leaving) {
        powerScreen.animate().cancel();
        powerScreen.setAlpha(1f);
        powerScreen.leaving = leaving;
        powerScreen.setContentDescription(leaving ? "Honda. Good Bye." : "Honda. Welcome.");
        starting = true;
        updateTargets();
        powerScreen.setVisibility(VISIBLE);
        powerScreen.invalidate();
        powerScreen.animate().alpha(0f).setStartDelay(leaving ? 2_500L : 2_220L)
                .setDuration(380L).withEndAction(this::hidePowerScreen).start();
    }

    boolean showingGoodbye() { return starting && powerScreen.leaving; }

    boolean hidePowerScreen() {
        if (!starting) return false;
        starting = false;
        powerScreen.animate().cancel();
        powerScreen.setVisibility(GONE);
        updateTargets();
        refresh();
        return true;
    }

    void trimCarCache() { photo = null; gauge = null; }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        scale = Math.min(w / (float) W, h / (float) H);
        offsetX = (w - W * scale) / 2;
        offsetY = (h - H * scale) / 2;
        for (int i = 0; i < hit.size(); i++) {
            Target v = hit.valueAt(i);
            v.measure(exact(Math.round(v.area.width() * scale)), exact(Math.round(v.area.height() * scale)));
        }
        powerScreen.measure(exact(w), exact(h));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < hit.size(); i++) {
            Target v = hit.valueAt(i);
            int x = Math.round(offsetX + v.area.left * scale);
            float top = v.area.top + Math.max(0, v.cardTop());
            int y = Math.round(offsetY + top * scale);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
        powerScreen.layout(0, 0, r - l, b - t);
    }

    private ConsolePalette glassPalette() { return ConsolePalette.glassForNight(data.night); }

    @Override protected void onDraw(Canvas canvas) {
        ConsolePalette base = ConsolePalette.forNight(data.night), glass = glassPalette();
        int backdrop = data.night ? base.base : ConsolePalette.HOME_DAY_TINT;
        canvas.drawColor(backdrop);
        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale, scale);
        canvas.clipRect(0, 0, W, H);
        round(canvas, 0, 0, W, H, 0, backdrop, data.night ? nightBackdrop : dayBackdrop);
        canvas.save(); canvas.clipPath(stage); homeMap.draw(canvas, data.night, locationBox); canvas.restore();
        stroke(canvas, DashboardCamera.LEFT + .5f, DashboardCamera.TOP + .5f, DashboardCamera.RIGHT - .5f,
                DashboardCamera.BOTTOM - .5f, 18, data.night ? base.edge : ConsolePalette.HOME_DAY_EDGE, 1);
        if (!data.night) line(canvas, DashboardCamera.LEFT + 18, DashboardCamera.TOP + 1.25f,
                DashboardCamera.RIGHT - 18, DashboardCamera.TOP + 1.25f, 1, ConsolePalette.HOME_DAY_SHEEN);
        header(canvas, glass);
        vehicle(canvas, glass);
        mapControls(canvas, glass, base);
        widgets(canvas, glass);
        dock(canvas, glass);
        canvas.restore();
    }

    private void header(Canvas c, ConsolePalette p) {
        glassPanel(c, 0, 0, W, 69, 0);
        round(c, 20, 12, 63, 55, 11, p.ink, markFill);
        stroke(c, 20.5f, 12.5f, 62.5f, 54.5f, 11, 0xff765742, 1);
        drawBadge(c, 41.5f, 33.5f, 28);
        float clockWidth = width(data.clock, 27, instrument);
        text(c, data.clock, 76, 36, 27, instrument, p.ink);
        text(c, data.period, 79 + clockWidth, 36, 9, mono, p.accent);
        letter(c, data.date, 77, 51, 8.5f, mono, p.muted, .52f);
        line(c, 189, 19, 189, 49, 1, p.edge);
        letter(c, "VEZEL", 203, 31, 14, instrument, p.ink, 2.6f);
        letter(c, "DRIVE CONSOLE", 203, 45, 8, mono, p.muted, .8f);
        if (data.setupNeeded) {
            panel(c, 627, 17, 688, 51, 7, p.selected, p.selectedEdge);
            center(c, "SETUP", 657.5f, 37, 9, mono, p.selectedInk);
        }
        icon(c, data.weatherIcon, 704, 22, 23, p.accent);
        text(c, data.temperature, 733, 40, 19, instrument, p.ink);
        boolean fixed = "GPS FIX".equals(data.gps);
        panel(c, 777, 17, 862, 51, 7, fixed ? p.goodBg : p.inset, fixed ? p.goodEdge : p.edge);
        circle(c, 785, 34, 2.4f, fixed ? p.good : p.muted);
        text(c, trim(data.gps, 67, 8.2f, mono), 792, 37, 8.2f, mono, fixed ? p.good : p.muted);
        panel(c, 870, 12, 951, 56, 10, data.night ? p.selected : p.panel, data.night ? p.selectedEdge : p.edge);
        icon(c, data.night ? R.drawable.ic_moon : R.drawable.ic_sun, 883, 26, 16, p.accent);
        letter(c, themeName(data.themeMode), 907, 38, 9, mono, p.accent, .55f);
        panel(c, 960, 12, 1004, 56, 10, p.panel, p.edge);
        icon(c, R.drawable.ic_settings, 973, 25, 18, p.accent);
    }

    private void vehicle(Canvas c, ConsolePalette p) {
        glassPanel(c, 32, 91, 262, 506, 13);
        letter(c, "HONDA  /  2014", 44, 113, 9, mono, p.accent, 1.05f);
        text(c, "Vezel Hybrid", 43, 140, 27, instrument, p.ink);
        circle(c, 48, 151, 3.2f, 0xff933f58);
        letter(c, "RU3 / WINE RED", 55, 154, 8, mono, p.muted, .45f);
        right(c, data.night ? "NIGHT MODE" : "DAYLIGHT", 250, 154, 8, mono, p.muted);
        line(c, 44, 160, 250, 160, 1, p.edge);
        String value = data.speed < 0 ? "—" : Integer.toString(data.speed);
        if (data.dialGauge) {
            c.save(); c.translate(147, 219); c.scale(.52f, .52f); c.translate(-DIAL_X, -DIAL_Y);
            boolean drawn = drawDial(c, value, p); c.restore();
            if (!drawn) drawSpeedRail(c, value, p);
        } else drawSpeedRail(c, value, p);
        if (data.over) {
            panel(c, 44, 280, 250, 309, 7, p.warningBg, p.warningEdge);
            icon(c, R.drawable.ic_warning, 52, 286, 17, p.warning);
            letter(c, "LIMIT REACHED", 76, 293, 8, mono, p.warning, .55f);
            text(c, data.limit + " km/h  ·  Slow down", 76, 304, 9, bold, p.warning);
        } else {
            circle(c, 115, 294, 10, 0xffaf5149);
            circle(c, 115, 294, 8.4f, 0xfffbf3eb);
            center(c, data.speedAlert ? Integer.toString(data.limit) : "–", 115, 298, 10, instrument, 0xff291d21);
            letter(c, "SPEED ALERT", 132, 297, 8, mono, p.muted, .6f);
        }
        drawPhoto(c, p);
        if (data.registration.isEmpty()) letter(c, "PHOTO LIGHTS", 44, 442, 8, mono, p.muted, .65f);
        else {
            letter(c, "REGISTRATION", 44, 432, 7, mono, p.muted, .5f);
            text(c, trim(data.registration, 130, 12, instrument), 44, 447, 12, instrument, p.accent);
        }
        int lampInk = data.lamps ? p.good : p.muted;
        panel(c, 184, 422, 250, 451, 7, data.lamps ? p.goodBg : p.inset, data.lamps ? p.goodEdge : p.edge);
        icon(c, R.drawable.ic_headlights, 196, 429, 16, lampInk);
        text(c, data.lamps ? "ON" : "OFF", 220, 440, 9, mono, lampInk);
        line(c, 44, 456, 250, 456, 1, p.edge);
        line(c, 111, 462, 111, 495, 1, p.edge); line(c, 180, 462, 180, 495, 1, p.edge);
        tripStat(c, "TRIP", data.trip, "km", 47, p);
        tripStat(c, "DRIVE", data.drive, "", 117, p);
        tripStat(c, "AVG", data.average, "km/h", 186, p);
    }

    private void tripStat(Canvas c, String caption, String number, String unit, int x, ConsolePalette p) {
        letter(c, caption, x, 471, 8, mono, p.muted, .65f);
        String value = trim(number, unit.isEmpty() ? 60 : 41, 14, instrument);
        text(c, value, x, 490, 14, instrument, p.ink);
        if (!unit.isEmpty() && !"—".equals(value)) text(c, unit, x + width(value, 14, instrument) + 2, 490, 8, basic, p.muted);
    }

    private void drawSpeedRail(Canvas c, String value, ConsolePalette p) {
        int readout = data.over ? p.warning : p.ink;
        center(c, value, 147, 222, data.speed >= 100 ? 54 : 61, instrument, readout);
        center(c, "GPS km/h", 147, 243, 10, mono, p.muted);
        int lit = Math.round(GaugeScale.progress(data.speed) * 27);
        for (int i = 0; i < 27; i++) {
            float l = 49 + i * 7.35f;
            round(c, l, 263, l + 4.9f, 267, 1.5f, i >= lit ? p.edge : data.over ? p.warning : p.accent, null);
        }
    }

    private boolean drawDial(Canvas c, String value, ConsolePalette p) {
        if (gauge == null || gaugeNight != data.night) {
            gauge = loadBitmap(data.night ? "dial-night.webp" : "dial-day.webp");
            gaugeNight = data.night;
        }
        if (gauge == null) return false;
        prepare(Color.WHITE, Paint.Style.FILL, 0, null);
        c.drawBitmap(gauge, null, dialFace, paint);
        if (data.speed >= 0) {
            float sweep = GaugeScale.angle(data.speed) - GaugeScale.START;
            if (sweep > 0) {
                if (data.night) {
                    prepare(0x4040c7fa, Paint.Style.STROKE, 6, null);
                    c.drawArc(dialArc, GaugeScale.START, sweep, false, paint);
                }
                prepare(Color.WHITE, Paint.Style.STROKE, 2.8f, data.night ? dialNightArc : dialDayArc);
                c.drawArc(dialArc, GaugeScale.START, sweep, false, paint);
            }
            c.save();
            c.translate(DIAL_X, DIAL_Y);
            c.rotate(GaugeScale.angle(data.speed));
            if (data.night) line(c, -10, 0, 81, 0, 7, 0x3dff684c);
            prepare(Color.WHITE, Paint.Style.FILL, 0, data.night ? nightNeedle : dayNeedle);
            c.drawPath(needle, paint);
            line(c, -12, -.8f, 72, -.8f, 1, 0x99ffe2b6);
            c.restore();
        }
        circle(c, DIAL_X, DIAL_Y, 11, data.night ? 0xff8eaab8 : 0xff6c8396);
        circle(c, DIAL_X, DIAL_Y, 8.4f, data.night ? 0xff172038 : 0xffc8d5dd);
        circle(c, DIAL_X, DIAL_Y, 3.6f, data.night ? 0xffcae5f2 : 0xff4a647d);
        center(c, value, DIAL_X, 297, 43, instrument,
                data.over ? (data.night ? 0xffffb897 : 0xff983d29) : data.night ? 0xffe7f6fd : 0xff183551);
        center(c, "GPS km/h", DIAL_X, 316, 14, mono, data.night ? 0xffa2c7dd : 0xff3b5a73);
        return true;
    }

    private void drawPhoto(Canvas c, ConsolePalette p) {
        final float left = 46, top = 313, right = 248, bottom = 415;
        panel(c, 44, 311, 250, 417, 8, p.inset, p.edge);
        Bitmap frame = car(data.night, data.lamps);
        if (frame == null) {
            center(c, "Vehicle photo unavailable", 147, 369, 11, bold, p.muted);
            return;
        }
        // Fit the complete original composition; don't tint even the night versions.
        float fit = Math.min((right - left) / frame.getWidth(), (bottom - top) / frame.getHeight());
        float width = frame.getWidth() * fit, height = frame.getHeight() * fit;
        float x = (left + right - width) / 2, y = (top + bottom - height) / 2;
        box.set(x, y, x + width, y + height);
        prepare(Color.WHITE, Paint.Style.FILL, 0, null);
        c.drawBitmap(frame, null, box, paint);
    }

    private void mapControls(Canvas c, ConsolePalette p, ConsolePalette mapSkin) {
        glassPanel(c, 275, 93, 533, 146, 9);
        icon(c, R.drawable.ic_search, 289, 110, 19, p.accent);
        text(c, "Where to?", 317, 117, 17, instrument, p.ink);
        text(c, "Sri Lanka offline navigation", 317, 134, 10, basic, p.muted);
        line(c, 510, 115, 515, 120, 1.4f, p.muted); line(c, 515, 120, 510, 125, 1.4f, p.muted);
        float mapRight = widgets.size() == 0 ? 992 : 767;
        glassPanel(c, mapRight - 36, 93, mapRight, 136, 9);
        center(c, "N", mapRight - 18, 110, 10, mono, p.ink);
        c.save(); c.translate(mapRight - 18, 121); c.rotate(homeMap.rotation());
        prepare(p.accent, Paint.Style.STROKE, 1.2f, null); c.drawPath(northArrow, paint);
        c.restore();
        locationControl(c, mapSkin);
        if (!homeMap.followView() || homeMap.inCoverage()) {
            glassPanel(c, mapRight - 79, 466, mapRight, 490, 7);
            int meters = homeMap.scaleMeters();
            float x = mapRight - 71, end = x + (float) LankaMapScale.barPixels(meters, homeMap.zoom());
            center(c, meters + " m", (x + end) / 2, 478, 8, mono, p.muted);
            line(c, x, 485, end, 485, 1, p.ink); line(c, x, 482, x, 485, 1, p.ink); line(c, end, 482, end, 485, 1, p.ink);
        }
        round(c, 275, 494, 457, 507, 4, data.night ? mapSkin.panel : ConsolePalette.HOME_DAY_TAG, null);
        text(c, "© OpenStreetMap contributors · ODbL", 279, 504, 8, mono,
                data.night ? mapSkin.muted : ConsolePalette.HOME_DAY_TAG_INK);
    }

    private void locationControl(Canvas c, ConsolePalette p) {
        boolean expanded = homeLocation.expanded();
        float top = locationBox.top, right = locationBox.right, x = LOC_LEFT + 10;
        float controlRight = expanded ? right - LOC_CLOSE_SIZE : right;
        panel(c, LOC_LEFT, top, right, LOC_BOTTOM, 9, data.night ? p.panel : ConsolePalette.HOME_DAY_TAG,
                data.night ? p.edge : ConsolePalette.HOME_DAY_EDGE);
        if (!data.night) {
            c.save(); c.translate(LOC_LEFT, top);
            round(c, 1, 1, right - LOC_LEFT - 1, LOC_BOTTOM - top - 1, 8, Color.WHITE, dayLocateSheen);
            c.restore();
        }
        int accent = data.night ? p.accent : ConsolePalette.HOME_DAY_TAG_INK;
        int muted = data.night ? p.muted : ConsolePalette.HOME_DAY_TAG_INK;
        circle(c, x + 2, top + 14, 2.3f, homeMap.hasFix() ? DashboardMap.gpsBlue(data.night) : accent);
        letter(c, locationStatus, x + 11, top + 17, 8, mono, accent, .5f);
        icon(c, R.drawable.ic_locate, controlRight - 27, top + (expanded ? 9 : 14), 17, accent);
        float usable = controlRight - x - (expanded ? 8 : 32);
        float titleSize = expanded ? 15 : homeMap.hasFix() ? 12 : 13;
        text(c, trim(locationTitle, usable, titleSize, instrument), x, top + (expanded ? 37 : 34), titleSize, instrument, p.ink);
        if (!expanded) return;
        float closeX = right - LOC_CLOSE_SIZE / 2f, closeY = top + LOC_CLOSE_SIZE / 2f;
        line(c, closeX - 4, closeY - 4, closeX + 4, closeY + 4, 1.5f, muted);
        line(c, closeX - 4, closeY + 4, closeX + 4, closeY - 4, 1.5f, muted);
        text(c, trim(locationHint, usable, 11, basic), x, top + 54, 11, basic, muted);
        text(c, locationNumbers, x, top + 73, 11, mono, p.ink);
    }

    private void widgets(Canvas c, ConsolePalette p) {
        for (DashboardWidget item : WIDGETS) {
            int top = widgetTops[item.ordinal()];
            if (top < 0) continue;
            c.save(); c.translate(0, top);
            glassPanel(c, 780, 0, 992, item.height, 13);
            switch (item) {
                case MUSIC: player(c, p); break;
                case WEATHER: conditions(c, p); break;
                case COMPASS: heading(c, p); break;
                case TRIP: tripWidget(c, p); break;
                case GPS: gpsWidget(c, p); break;
            }
            c.restore();
        }
        for (int i = 0; i < widgets.apps.size(); i++) {
            c.save(); c.translate(0, appTops[i]);
            appWidget(c, p, i);
            c.restore();
        }
    }

    private void appWidget(Canvas c, ConsolePalette p, int slot) {
        glassPanel(c, 780, 0, 992, WidgetSelection.APP_HEIGHT, 13);
        letter(c, "APP SHORTCUT", 793, 25, 9, mono, p.accent, .9f);
        line(c, 973, 18, 978, 23, 1.3f, p.muted);
        line(c, 978, 23, 973, 28, 1.3f, p.muted);
        panel(c, 793, 43, 837, 87, 9, p.selected, p.selectedEdge);
        Bitmap logo = appLogos[slot];
        if (logo != null) centerCrop(c, logo, 799, 49, 831, 81);
        else icon(c, R.drawable.ic_apps, 804, 54, 22, p.accent);
        String label = appNames[slot];
        text(c, label == null ? "App unavailable" : trim(label, 133, 16, bold), 845, 62, 16, bold, p.ink);
        text(c, label == null ? "Tap to manage" : "Tap to open", 845, 80, 10, basic, p.muted);
    }

    private void player(Canvas c, ConsolePalette p) {
        circle(c, 795, 19, 2.4f, p.accent);
        letter(c, "NOW PLAYING", 804, 22, 9, mono, p.accent, .75f);
        panel(c, 793, 36, 840, 83, 8, p.selected, p.selectedEdge);
        if (data.art != null && !data.art.isRecycled()) {
            c.save(); c.clipPath(cover); centerCrop(c, data.art, 793, 36, 840, 83); c.restore();
        } else icon(c, R.drawable.ic_music, 805, 47, 23, p.accent);
        text(c, trim(data.track, 128, 14, bold), 850, 51, 14, bold, p.ink);
        text(c, trim(data.artist, 128, 10, basic), 850, 67, 10, basic, p.muted);
        letter(c, data.playing ? "PLAYING" : "MEDIA CONTROLS", 850, 80, 7, mono, p.accent, .45f);
        line(c, 793, 92, 979, 92, 1, p.edge);
        icon(c, R.drawable.ic_previous, 805, 114, 18, p.ink);
        round(c, 864, 100, 908, 144, 22, Color.WHITE, buttonFill);
        stroke(c, 864.5f, 100.5f, 907.5f, 143.5f, 22, p.selectedEdge, 1);
        icon(c, data.playing ? R.drawable.ic_pause : R.drawable.ic_play, 875, 111, 22, 0xff492920);
        icon(c, R.drawable.ic_next, 950, 114, 18, p.ink);
    }

    private void conditions(Canvas c, ConsolePalette p) {
        letter(c, "WEATHER", 793, 30, 9, mono, p.accent, 1.05f);
        right(c, trim(data.place, 107, 8, mono), 979, 30, 8, mono, p.muted);
        icon(c, data.weatherIcon, 794, 48, 31, p.accent);
        text(c, data.temperature, 835, 70, 31, instrument, p.ink);
        if (!"—".equals(data.temperature)) text(c, "C", 837 + width(data.temperature, 31, instrument), 70, 13, basic, p.muted);
        text(c, trim(data.weatherCondition, 144, 10, basic), 835, 88, 10, basic, p.muted);
    }

    private void tripWidget(Canvas c, ConsolePalette p) {
        letter(c, "TRIP SUMMARY", 793, 25, 9, mono, p.accent, .9f);
        icon(c, R.drawable.ic_trip, 958, 14, 19, p.accent);
        String distance = trim(data.trip, 148, 30, instrument);
        text(c, distance, 793, 65, 30, instrument, p.ink);
        text(c, "km", 798 + width(distance, 30, instrument), 65, 13, basic, p.muted);
        line(c, 793, 76, 979, 76, 1, p.edge);
        text(c, trim("Drive " + data.drive + "   ·   Avg " + data.average
                + ("—".equals(data.average) ? "" : " km/h"), 186, 11, basic), 793, 95, 11, basic, p.muted);
    }

    private String gpsState() {
        switch (data.gps) {
            case "GPS FIX": return "GPS ready";
            case "GPS OFF": return "Location off";
            case "GPS PAUSED": return "GPS paused";
            case "ENABLE GPS": return "Enable location";
            default: return "Waiting for GPS";
        }
    }

    private void gpsWidget(Canvas c, ConsolePalette p) {
        letter(c, "GPS STATUS", 793, 25, 9, mono, p.accent, .9f);
        boolean fixed = "GPS FIX".equals(data.gps);
        int ink = fixed ? p.good : p.accent;
        panel(c, 793, 40, 827, 74, 8, fixed ? p.goodBg : p.selected, fixed ? p.goodEdge : p.selectedEdge);
        icon(c, R.drawable.ic_navigation, 800, 47, 20, ink);
        text(c, trim(gpsState(), 144, 16, bold), 835, 61, 16, bold, p.ink);
        text(c, "Tap for GPS setup", 835, 80, 10, basic, p.muted);
    }

    private void heading(Canvas c, ConsolePalette p) {
        letter(c, "COMPASS", 793, 22, 9, mono, p.accent, 1.05f);
        boolean hasCourse = data.heading >= 0;
        String source = hasCourse ? "GPS COURSE" : "WAITING";
        float badgeX = 979 - width(source, 8, mono) - 19;
        int sourceInk = hasCourse ? p.selectedInk : p.muted;
        panel(c, badgeX, 10, 979, 26, 8, hasCourse ? p.selected : p.inset, hasCourse ? p.selectedEdge : p.edge);
        circle(c, badgeX + 7, 18, 1.9f, sourceInk);
        text(c, source, badgeX + 13, 21, 8, mono, sourceInk);
        line(c, 793, 30, 979, 30, 1, p.edge);
        drawCompass(c, p, hasCourse);

        float readout = 882;
        String degrees = hasCourse ? Integer.toString(data.heading) : "—";
        text(c, degrees, readout, 77, 31, instrument, p.ink);
        if (hasCourse) {
            float unitX = readout + width(degrees, 31, instrument) + 2;
            text(c, "°", unitX, 66, 18, instrument, p.accent);
            String direction = TripMeter.compass(data.heading);
            float tagX = unitX + width("°", 18, instrument) + 7;
            float tagWidth = width(direction, 9, mono) + 10;
            if (tagX + tagWidth <= 980) {
                panel(c, tagX, 59, tagX + tagWidth, 77, 5, p.inset, p.edge);
                center(c, direction, tagX + tagWidth / 2, 71, 9, mono, p.accent);
            }
        }
        text(c, hasCourse ? TripMeter.compassName(data.heading) : "Move to see heading", readout, 94, 10, basic, p.muted);
    }

    private void drawCompass(Canvas c, ConsolePalette p, boolean hasCourse) {
        // North stays at the top. The needle and perimeter marker share the same GPS rotation.
        c.save(); c.translate(831, 72); c.scale(.93f, .93f);
        circle(c, 0, 0, 39.5f, p.inset);
        prepare(p.edge, Paint.Style.STROKE, .75f, null);
        c.drawCircle(0, 0, 39.5f, paint); c.drawCircle(0, 0, 34.75f, paint);
        line(c, 0, -15, 0, 15, .75f, p.edge); line(c, -15, 0, 15, 0, .75f, p.edge);
        prepare((p.muted & 0x00ffffff) | 0xa6000000, Paint.Style.STROKE, .85f, null); c.drawPath(compassMinor, paint);
        prepare(p.muted, Paint.Style.STROKE, 1.35f, null); c.drawPath(compassMajor, paint);
        line(c, 0, -36.5f, 0, -30.5f, 1.35f, p.accent);
        center(c, "N", 0, -18.5f, 8, mono, p.accent);
        center(c, "E", 23, 2.75f, 8, mono, p.muted); center(c, "S", 0, 24.5f, 8, mono, p.muted);
        center(c, "W", -23, 2.75f, 8, mono, p.muted);
        if (hasCourse) {
            c.rotate(data.heading);
            circle(c, 0, -36.5f, 3.45f, p.inset); circle(c, 0, -36.5f, 2.35f, p.accent);
            prepare(p.selectedEdge, Paint.Style.FILL, 0, null); c.drawPath(compassTail, paint);
            prepare(p.accent, Paint.Style.FILL, 0, null); c.drawPath(compassForward, paint);
            prepare(p.selectedInk, Paint.Style.FILL, 0, null); c.drawPath(compassFacet, paint);
            circle(c, 0, 0, 3, p.accent); circle(c, 0, 0, 2.25f, p.panel);
        } else {
            prepare(p.muted, Paint.Style.STROKE, 1, null); c.drawCircle(0, 0, 3, paint);
        }
        c.restore();
    }

    private static Path compassTicks(boolean major) {
        Path ticks = new Path();
        for (int i = 1; i < 24; i++) {
            if ((i % 3 == 0) != major) continue;
            double angle = Math.toRadians(i * 15);
            float x = (float) Math.sin(angle), y = (float) -Math.cos(angle);
            float inner = i % 6 == 0 ? 30.5f : major ? 32 : 34;
            ticks.moveTo(x * 36.5f, y * 36.5f);
            ticks.lineTo(x * inner, y * inner);
        }
        return ticks;
    }

    private void dock(Canvas c, ConsolePalette p) {
        glassPanel(c, 20, DOCK_TOP, 1004, DOCK_BOTTOM, 12);
        for (int i = 0; i < SHORTCUTS.length; i++) {
            float left = 24 + i * DOCK_STEP, mid = left + DOCK_TOUCH / 2;
            icon(c, SHORTCUT_ICONS[i], mid - 9, DOCK_MID - 17, 18, p.ink);
            center(c, SHORTCUTS[i], mid, DOCK_MID + 15, 10, bold, p.muted);
        }
    }

    private void drawBadge(Canvas c, float cx, float cy, int width) {
        if (badge == null) return;
        int height = Math.round(width * badge.getIntrinsicHeight() / (float) badge.getIntrinsicWidth());
        int x = Math.round(cx - width / 2f), y = Math.round(cy - height / 2f);
        badge.setBounds(x, y, x + width, y + height);
        badge.draw(c);
    }

    private Bitmap car(boolean night, boolean lit) {
        String asset = VehiclePhoto.asset(night, lit);
        // The left panel is small. Decode just one appropriately sized frame into RAM.
        int sample = scale > 1.5f ? 2 : 4;
        if (photo != null && asset.equals(photoAsset) && sample == photoSample) return photo;
        BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = sample;
        try (InputStream input = getContext().getAssets().open(asset)) { photo = BitmapFactory.decodeStream(input, null, options); }
        catch (IOException unavailable) { photo = null; }
        photoAsset = asset; photoSample = sample;
        return photo;
    }

    private Bitmap loadBitmap(String name) {
        try (InputStream input = getContext().getAssets().open(name)) {
            return BitmapFactory.decodeStream(input);
        } catch (IOException ignored) { return null; }
    }

    private void centerCrop(Canvas c, Bitmap b, float l, float t, float r, float bot) {
        float z = Math.max((r - l) / b.getWidth(), (bot - t) / b.getHeight());
        float w = b.getWidth() * z, h = b.getHeight() * z;
        float cx = (l + r) / 2, cy = (t + bot) / 2;
        box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        prepare(Color.WHITE, Paint.Style.FILL, 0, null);
        paint.setFilterBitmap(true);
        c.drawBitmap(b, null, box, paint);
    }

    private void icon(Canvas c, int id, float x, float y, int size, int color) {
        Drawable d = icons.get(id);
        if (d == null) {
            d = getContext().getDrawable(id);
            if (d == null) return;
            d = d.mutate();
            icons.put(id, d);
        }
        d.setTint(color);
        int l = Math.round(x), t = Math.round(y);
        d.setBounds(l, t, l + size, t + size);
        d.draw(c);
    }

    private void prepare(int color, Paint.Style style, float line, Shader shader) {
        paint.setShader(shader);
        paint.setColor(color);
        paint.setStyle(style);
        paint.setStrokeWidth(line);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2, float w, int color) {
        prepare(color, Paint.Style.STROKE, w, null);
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void circle(Canvas c, float x, float y, float r, int color) {
        prepare(color, Paint.Style.FILL, 0, null);
        c.drawCircle(x, y, r, paint);
    }

    private void round(Canvas c, float l, float t, float r, float b, float radius, int color, Shader shade) {
        prepare(color, Paint.Style.FILL, 0, shade);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private void stroke(Canvas c, float l, float t, float r, float b, float radius, int color, float width) {
        prepare(color, Paint.Style.STROKE, width, null);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    // One alpha gradient per fixed panel height. No extra map render or blur layer on the head unit.
    private void glassPanel(Canvas c, float l, float t, float r, float b, float radius) {
        float width = r - l;
        int height = Math.round(b - t);
        boolean night = data.night;
        SparseArray<Shader> shades = night ? nightGlass : dayGlass;
        Shader shade = shades.get(height);
        if (shade == null) {
            shade = gradient(0, 0, 0, height, night ? ConsolePalette.GLASS_NIGHT_TOP : ConsolePalette.GLASS_DAY_TOP,
                    night ? ConsolePalette.GLASS_NIGHT_BOTTOM : ConsolePalette.GLASS_DAY_BOTTOM);
            shades.put(height, shade);
        }
        c.save(); c.translate(l, t);
        round(c, 0, 0, width, height, radius, Color.WHITE, shade);
        int rim = night ? ConsolePalette.GLASS_NIGHT_RIM : ConsolePalette.GLASS_DAY_RIM;
        if (radius == 0) line(c, 0, height - .5f, width, height - .5f, 1, rim);
        else {
            stroke(c, .5f, .5f, width - .5f, height - .5f, radius, rim, 1);
            line(c, radius + 2, 1.25f, width - radius - 2, 1.25f, .75f, 0x24ffffff);
        }
        c.restore();
    }

    private void panel(Canvas c, float l, float t, float r, float b, float radius, int fill, int border) {
        round(c, l, t, r, b, radius, fill, null);
        stroke(c, l + .5f, t + .5f, r - .5f, b - .5f, radius, border, 1);
    }

    private void text(Canvas c, String value, float x, float y, float size, Typeface font, int color) {
        textStyle(size, font, color);
        c.drawText(value, x, y, textPaint);
    }

    private void center(Canvas c, String value, float x, float y, float size, Typeface font, int color) {
        text(c, value, x - width(value, size, font) / 2, y, size, font, color);
    }

    private void right(Canvas c, String value, float x, float y, float size, Typeface font, int color) {
        text(c, value, x - width(value, size, font), y, size, font, color);
    }

    private void letter(Canvas c, String value, float x, float y, float size, Typeface font, int color, float tracking) {
        textStyle(size, font, color);
        for (int i = 0; i < value.length(); i++) {
            c.drawText(value, i, i + 1, x, y, textPaint);
            x += textPaint.measureText(value, i, i + 1) + tracking;
        }
    }

    private void textStyle(float size, Typeface font, int color) {
        textPaint.setTextSize(size);
        textPaint.setTypeface(font);
        textPaint.setColor(color);
    }

    private float width(String value, float size, Typeface font) {
        textStyle(size, font, Color.WHITE);
        return textPaint.measureText(value);
    }

    private String trim(String value, float maxWidth, float size, Typeface font) {
        textStyle(size, font, Color.WHITE);
        return TextUtils.ellipsize(value, textPaint, maxWidth, TextUtils.TruncateAt.END).toString();
    }

    private static Shader gradient(float x1, float y1, float x2, float y2, int a, int b) {
        return new LinearGradient(x1, y1, x2, y2, a, b, Shader.TileMode.CLAMP);
    }

    private static Path polygon(float... points) {
        Path p = new Path();
        p.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
        p.close();
        return p;
    }

    private static Path roundedPath(float l, float t, float r, float b, float radius) {
        Path p = new Path();
        p.addRoundRect(l, t, r, b, radius, radius, Path.Direction.CW);
        return p;
    }

    private static int exact(int size) { return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY); }

    private final class Target extends View {
        final RectF area;
        final DashboardWidget widget;
        final int appSlot;

        Target(Context context, RectF area, DashboardWidget widget, int appSlot) {
            super(context);
            this.area = area;
            this.widget = widget;
            this.appSlot = appSlot;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        int cardTop() {
            if (appSlot >= 0) return appTops[appSlot];
            return widget == null ? 0 : widgetTops[widget.ordinal()];
        }

        void description(String s) {
            if (!TextUtils.equals(getContentDescription(), s)) setContentDescription(s);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (isClickable()) info.setClassName(Button.class.getName());
        }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (isPressed()) round(c, 1, 1, getWidth() - 1, getHeight() - 1, 10 * scale, 0x26f5aa71, null);
            if (isFocused()) stroke(c, 1, 1, getWidth() - 1, getHeight() - 1, 10 * scale, glassPalette().accent, Math.max(1, 2 * scale));
        }
    }

    private final class PowerScreen extends View {
        boolean leaving;
        private final Shader background = new RadialGradient(512, 282, 380, new int[]{0xff302018, 0xff100d10, 0xff09090b},
                new float[]{0, .62f, 1f}, Shader.TileMode.CLAMP);
        private final Shader halo = new RadialGradient(512, 267, 139, 0x52ffb95a, 0x00ffb95a, Shader.TileMode.CLAMP);

        PowerScreen(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            setClickable(true); // Cover the dashboard during the short sequence.
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(0xff09090b);
            c.save(); c.translate(offsetX, offsetY); c.scale(scale, scale);
            round(c, 0, 0, W, H, 0, Color.WHITE, background);
            round(c, 373, 128, 651, 406, 0, Color.WHITE, halo);
            drawBadge(c, 512, 255, 184);
            String greeting = leaving ? "GOOD BYE" : "Welcome";
            float tracking = leaving ? 6 : 3.3f;
            float size = 37;
            letter(c, greeting, 512 - (width(greeting, size, instrument) + (greeting.length() - 1) * tracking) / 2,
                    365, size, instrument, 0xffffd98f, tracking);
            String sub = "H O N D A   /   V E Z E L";
            center(c, sub, 512, 395, 9.5f, mono, 0xffb99066);
            c.restore();
        }
    }
}
