package lk.vezel.console;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;

import lk.vezel.console.nav.LankaGuidance;
import lk.vezel.console.nav.LankaGuidance.Fix;
import lk.vezel.console.nav.LankaGuidance.State;
import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaMap.Place;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter;
import lk.vezel.console.nav.LankaRouter.Route;
import lk.vezel.console.nav.LankaRouter.Step;

/** Internal GPS navigation; leaving this screen never closes or controls media apps. */
public final class LankaNavigationActivity extends Activity {
    private static final int GPS = 85, PICK_MAP = 86;
    private static final String ONLINE_LAYER = "nav_openfreemap";
    static final String FIND_DESTINATION = "lk.vezel.console.FIND_DESTINATION";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<TextView> copy = new ArrayList<>(), subdued = new ArrayList<>();
    private final List<Button> controls = new ArrayList<>();
    private final DriveTracking.Observer gpsObserver = (fix, warning) -> refreshFix();
    private final Runnable themed = this::theme;
    private final Runnable pulse = new Runnable() {
        @Override public void run() { if (started) { refreshFix(); main.postDelayed(this, 1000); } }
    };
    private final BroadcastReceiver locationState = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!started) return;
            tracking.refresh(); updateBasemap();
        }
    };

    private DriveTracking tracking;
    private HeadlightSync lights;
    private LankaMapFiles files;
    private ConnectivityManager connection;
    private LankaMap data;
    private Uri pendingImport;
    private Route route;
    private Place start, destination;
    private Point live;
    private Fix gpsFix;
    private LankaGuidance navigation;
    private boolean started, listening, destroyed, loading, installing, routing, guiding, follow, outside;
    private boolean onlineLayer, onlineAvailable, findOnEntry;
    private long reroutedAt = -30_000;
    private int fileJob, routeJob, placeJob;
    private Future<?> fileWork, routeWork, placeWork;
    private String notice = "", stage = "";
    private int progress = -1;
    private ConsolePalette palette;
    private LankaMapView map;
    private LinearLayout page, sidebar, guidance;
    private ScrollView sidebarScroll;
    private TextView brand, status, kicker, title, description, arrow, metric, then, note, attribution, layerBadge;
    private Button dataButton, search, origin, primary, secondary, locate, overview, layerButton;
    private ProgressBar bar;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        files = new LankaMapFiles(this);
        findOnEntry = saved == null && getIntent() != null && getIntent().getBooleanExtra(FIND_DESTINATION, false);
        connection = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        onlineLayer = getPreferences(MODE_PRIVATE).getBoolean(ONLINE_LAYER, false);
        tracking = DriveTracking.get(this);
        lights = HeadlightSync.get(this);
        createUi(); theme();
        ConsoleWindow.immersive(this);
        if (files.installed()) readInstalled();
        else render();
    }

    private void createUi() {
        page = column(); page.setPadding(dp(12), dp(6), dp(12), dp(5));
        setContentView(page);
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        Button home = control("‹  Dashboard", this::finish); add(header, home, dp(105), dp(42), 0);
        LinearLayout heading = column(); heading.setPadding(dp(10), 0, 0, 0);
        brand = text("VEZEL / NAVIGATION", 9, false); brand.setTypeface(Typeface.MONOSPACE); brand.setLetterSpacing(.13f);
        heading.addView(brand);
        TextView label = text("Sri Lanka maps", 23, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        heading.addView(label); add(header, heading, 0, -2, 1);
        status = text("", 11, true); status.setSingleLine(true); status.setGravity(Gravity.CENTER);
        status.setPadding(dp(9), dp(5), dp(9), dp(5)); add(header, status, -2, -2, 0);
        dataButton = control("Map data", this::mapData);
        LinearLayout.LayoutParams detail = new LinearLayout.LayoutParams(-2, dp(42)); detail.leftMargin = dp(7);
        header.addView(dataButton, detail);
        add(page, header, -1, dp(55), 0);

        LinearLayout body = new LinearLayout(this);
        add(page, body, -1, 0, 1);
        sidebarScroll = new ScrollView(this); sidebarScroll.setFillViewport(true);
        sidebar = column(); sidebar.setPadding(dp(13), dp(12), dp(13), dp(10));
        sidebarScroll.addView(sidebar, new ScrollView.LayoutParams(-1, -2));
        float width = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        add(body, sidebarScroll, dp(Math.max(167, Math.min(300, width * .35f))), -1, 0);
        kicker = text("OFFLINE MAP PACK", 10, true); kicker.setTypeface(Typeface.MONOSPACE); kicker.setLetterSpacing(.13f);
        sidebar.addView(kicker);
        title = text("Sri Lanka only", 26, true); title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
        spaced(sidebar, title, 4);
        description = quiet("", 13); spaced(sidebar, description, 6);
        guidance = new LinearLayout(this); guidance.setGravity(Gravity.CENTER_VERTICAL);
        guidance.setPadding(dp(9), dp(7), dp(9), dp(7));
        arrow = text("↑", 32, true); add(guidance, arrow, dp(40), -2, 0);
        metric = text("", 15, true); add(guidance, metric, 0, -2, 1); spaced(sidebar, guidance, 8);
        then = quiet("", 12); spaced(sidebar, then, 5);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        add(sidebar, bar, -1, dp(14), 0);
        search = control("Find destination", () -> search(false)); spaced(sidebar, search, 8);
        origin = control("Choose starting point", () -> search(true)); spaced(sidebar, origin, 5);
        primary = control("Download Sri Lanka", this::primary); spaced(sidebar, primary, 8);
        secondary = control("Import PBF file", this::secondary); spaced(sidebar, secondary, 5);
        note = quiet("", 11); spaced(sidebar, note, 8);
        FrameLayout mapFrame = new FrameLayout(this);
        map = new LankaMapView(this, new LankaMapView.Events() {
            @Override public void pin(Point point) {
                if (guiding || installing || routing) return;
                if (point.covered()) select(Place.pin(point), false);
                else toast("Choose a destination inside Sri Lanka.");
            }
            @Override public void moved() { follow = false; }
            @Override public void basemapChanged() { basemapLabel(); }
        });
        mapFrame.addView(map, new FrameLayout.LayoutParams(-1, -1));
        layerBadge = text("Saved map", 10, true);
        layerBadge.setMaxLines(1); layerBadge.setEllipsize(TextUtils.TruncateAt.END);
        layerBadge.setMaxWidth(dp(195)); layerBadge.setPadding(dp(8), dp(6), dp(8), dp(6));
        FrameLayout.LayoutParams legend = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        legend.topMargin = dp(7); legend.leftMargin = dp(7); mapFrame.addView(layerBadge, legend);
        LinearLayout tools = column();
        Button zoomIn = control("+", () -> map.zoom(1.65)); zoomIn.setContentDescription("Zoom in");
        Button zoomOut = control("−", () -> map.zoom(1 / 1.65)); zoomOut.setContentDescription("Zoom out");
        locate = control("GPS", this::locate); locate.setContentDescription("Recenter on your GPS location");
        overview = control("View", () -> { follow = false; if (route != null) map.fit(route); else map.island(); });
        overview.setContentDescription("Show the whole route or island");
        layerButton = control("Layer", this::chooseBasemap); layerButton.setContentDescription("Choose map layer");
        for (Button b : new Button[]{zoomIn, zoomOut, locate, overview, layerButton}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(50), dp(44)); lp.bottomMargin = dp(4); tools.addView(b, lp);
        }
        FrameLayout.LayoutParams actions = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        actions.topMargin = dp(7); actions.rightMargin = dp(7); mapFrame.addView(tools, actions);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, -1, 1); m.leftMargin = dp(8); body.addView(mapFrame, m);
        attribution = quiet("© OpenStreetMap contributors · ODbL    /    Geofabrik extract", 10);
        attribution.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        attribution.setPadding(0, dp(3), dp(4), dp(3)); attribution.setMinHeight(dp(22));
        attribution.setOnClickListener(v -> credits()); attribution.setFocusable(true);
        add(page, attribution, -1, -2, 0);
    }

    @Override protected void onStart() {
        super.onStart(); started = true;
        lights.watch(themed);
        IntentFilter filter = new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION);
        filter.addAction(Intent.ACTION_SCREEN_OFF); filter.addAction(Intent.ACTION_SCREEN_ON);
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(locationState, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(locationState, filter);
            listening = true;
        } catch (RuntimeException ignored) { /* The location provider also reports readiness changes. */ }
        tracking.observe(gpsObserver); // Same stream as the speed gauge/trip, even in dashboard-only mode.
        theme(); pulse.run(); keepScreen();
    }
    @Override protected void onResume() { super.onResume(); ConsoleWindow.immersive(this); tracking.refresh(); }
    @Override protected void onStop() {
        started = false; updateBasemap(); main.removeCallbacks(pulse); tracking.unobserve(gpsObserver); lights.unwatch(themed);
        if (listening) { unregisterReceiver(locationState); listening = false; }
        keepScreen(); super.onStop();
    }
    @Override protected void onDestroy() {
        destroyed = true;
        if (fileWork != null) fileWork.cancel(true);
        if (routeWork != null) routeWork.cancel(true);
        if (placeWork != null) placeWork.cancel(true);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
    @Override public void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); theme(); }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) { ConsoleWindow.immersive(this); findIfReady(); }
    }

    private void findIfReady() {
        if (!findOnEntry || loading || installing || !started || !hasWindowFocus() || isFinishing()) return;
        findOnEntry = false;
        if (data != null) search(false);
    }

    private void readInstalled() {
        loading = true; stage = "Opening the Sri Lanka map"; render();
        int ticket = ++fileJob;
        fileWork = LankaMapFiles.WORK.submit(() -> {
            try { publishMap(ticket, files.open()); }
            catch (IOException | RuntimeException e) { mapFailed(ticket, "The saved map could not be opened. Download or import it again."); }
            catch (OutOfMemoryError e) { mapFailed(ticket, "Not enough memory to open the map. Restart the unit and try again."); }
        });
    }
    private void install(Uri local) {
        if (installing || loading) return;
        clearRoute(); installing = true; notice = ""; stage = local == null ? "Connecting to Geofabrik" : "Reading map file"; progress = -1;
        int ticket = ++fileJob;
        render();
        fileWork = LankaMapFiles.WORK.submit(() -> {
            try {
                long[] last = {0};
                LankaMap loaded = files.install(local, (step, done, total) -> {
                    if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                    long now = SystemClock.elapsedRealtime();
                    if (now - last[0] < 180 && done > 0) return;
                    last[0] = now;
                    main.post(() -> {
                        if (destroyed || ticket != fileJob) return;
                        stage = step;
                        progress = total > 0 ? (int) (100 * done / total) : -1;
                        render();
                    });
                });
                publishMap(ticket, loaded);
            } catch (IOException e) {
                mapFailed(ticket, e instanceof java.net.SocketTimeoutException ? "Map download timed out. Retry on Wi-Fi or import a PBF file." : message(e, "Map download failed. Try Wi-Fi or import the Sri Lanka PBF."));
            } catch (RuntimeException e) { mapFailed(ticket, "Could not read or save the map file."); }
            catch (OutOfMemoryError e) { mapFailed(ticket, "Not enough memory to prepare the country map on this unit."); }
        });
    }
    private void publishMap(int ticket, LankaMap loaded) {
        main.post(() -> {
            if (destroyed || ticket != fileJob) return;
            data = loaded; loading = installing = false; notice = "";
            map.map(data);
            if (loaded == null) {
                clearRoute(); start = destination = null;
                map.pins(null, null); map.island();
            }
            render();
            importPending();
            findIfReady();
        });
    }
    private void mapFailed(int ticket, String warning) {
        main.post(() -> {
            if (destroyed || ticket != fileJob) return;
            loading = installing = false; notice = warning; render();
            importPending();
            findIfReady();
        });
    }
    private void cancelInstall() {
        ++fileJob;
        if (fileWork != null) fileWork.cancel(true);
        installing = false; notice = "Map setup cancelled."; render();
    }
    private void askDownload() {
        new AlertDialog.Builder(this).setTitle(data == null ? "Download Sri Lanka only?" : "Update Sri Lanka map?")
                .setMessage("Downloads only the Sri Lanka OpenStreetMap extract from Geofabrik (about 140 MB; size varies). Allow 580 MB of free space during setup. Use Wi-Fi and keep this screen open while parked. Once prepared, there’s no connection needed for search, routes or GPS guidance.")
                .setNegativeButton("Cancel", null).setPositiveButton("Download", (d, w) -> install(null)).show();
    }
    private void chooseFile() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { startActivityForResult(picker, PICK_MAP); }
        catch (RuntimeException unavailable) { toast("No Android file picker is installed. Use Download Sri Lanka instead."); }
    }
    @Override protected void onActivityResult(int request, int result, Intent reply) {
        super.onActivityResult(request, result, reply);
        if (request != PICK_MAP || result != RESULT_OK || reply == null || reply.getData() == null) return;
        Uri chosen = reply.getData();
        if (!"content".equals(chosen.getScheme())) { toast("Choose the Sri Lanka .osm.pbf file from storage."); return; }
        if (loading) pendingImport = chosen; else install(chosen);
    }
    private void importPending() {
        if (pendingImport == null) return;
        Uri file = pendingImport; pendingImport = null; install(file);
    }
    private void mapData() {
        if (guiding) { toast("End guidance before changing the map data."); return; }
        if (loading || installing) return;
        String state = data == null ? "Not installed."
                : String.format(Locale.ROOT, "Installed • %.1f MB%s", files.bytes() / 1e6, data.timestamp > 0
                ? "\nOSM snapshot: " + DateFormat.getDateInstance().format(new Date(data.timestamp * 1000L)) : "")
                + (data.enhancedIndex ? "" : "\nUpdate for expanded search");
        List<String> entries = new ArrayList<>();
        boolean installed = data != null || files.installed();
        entries.add(installed ? "Download / update Sri Lanka" : "Download Sri Lanka");
        entries.add("Import .osm.pbf");
        boolean ready = data != null;
        if (ready) entries.add("Map layer · " + layerChoice());
        int creditsItem = entries.size();
        entries.add("Map credits");
        if (installed) entries.add("Remove map");
        new AlertDialog.Builder(this).setTitle("Map data · Sri Lanka\n" + state)
                .setItems(entries.toArray(new String[0]), (d, item) -> {
                    if (item == 0) askDownload();
                    else if (item == 1) chooseFile();
                    else if (item == creditsItem) credits();
                    else if (ready && item == 2) chooseBasemap();
                    else confirmRemove();
                }).setNegativeButton("Close", null).show();
    }
    private void confirmRemove() {
        new AlertDialog.Builder(this).setTitle("Remove Sri Lanka offline map?")
                .setMessage("This only removes map data. Your dashboard settings and trip totals stay on the head unit.")
                .setNegativeButton("Keep map", null).setPositiveButton("Remove", (d, w) -> removeInstalled()).show();
    }
    private void removeInstalled() {
        if (loading || installing || guiding) return;
        // Ignore search results from the index we're about to remove.
        ++placeJob;
        if (placeWork != null) placeWork.cancel(true);
        loading = true; stage = "Removing the saved map"; progress = -1;
        int ticket = ++fileJob;
        render();
        fileWork = LankaMapFiles.WORK.submit(() -> {
            try { files.remove(); publishMap(ticket, null); }
            catch (IOException | RuntimeException e) { mapFailed(ticket, "Could not remove the saved map."); }
        });
    }
    private String layerChoice() { return onlineLayer ? "OpenFreeMap" : "Saved map"; }

    private void chooseBasemap() {
        if (data == null || installing || loading || guiding || routing) return;
        new AlertDialog.Builder(this).setTitle("Map layer · " + layerChoice())
                .setMessage("Saved map works without internet. OpenFreeMap adds online roads, parks, water and buildings using adapted Liberty and Dark styles. It receives the tile coordinates of your view, including when the map follows GPS. Search, routes and guidance still use your saved map. No live traffic.")
                .setNeutralButton("Saved map", (d, w) -> selectBasemap(false))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("OpenFreeMap", (d, w) -> selectBasemap(true)).show();
    }

    private void selectBasemap(boolean online) {
        onlineLayer = online;
        getPreferences(MODE_PRIVATE).edit().putBoolean(ONLINE_LAYER, online).apply();
        if (online && map.basemapState() == OpenFreeMapLayer.State.UNAVAILABLE) map.onlineDetail(false);
        updateBasemap();
    }

    private boolean canLoadTiles() {
        try {
            if (connection == null) return false;
            Network network = connection.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : connection.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (RuntimeException unavailable) { return false; }
    }

    private void updateBasemap() {
        boolean ready = data != null && !loading && !installing;
        onlineAvailable = onlineLayer && ready && started && tracking.interactive() && canLoadTiles();
        map.onlineDetail(onlineAvailable);
        visible(layerButton, ready); layerButton.setEnabled(!guiding && !routing);
        visible(layerBadge, ready);
        basemapLabel();
    }

    private void basemapLabel() {
        OpenFreeMapLayer.State state = map.basemapState();
        text(layerBadge, state == OpenFreeMapLayer.State.ONLINE ? "OpenFreeMap · Online"
                : state == OpenFreeMapLayer.State.LOADING ? "Saved map · Loading detail"
                : state == OpenFreeMapLayer.State.UNAVAILABLE ? "Saved map · Detail unavailable"
                : onlineLayer && !onlineAvailable ? "Saved map · Offline" : "Saved map");
        text(attribution, state == OpenFreeMapLayer.State.ONLINE
                ? "© OpenMapTiles · © OpenStreetMap contributors · ODbL"
                : "© OpenStreetMap contributors · ODbL    /    Geofabrik extract");
    }

    private void credits() {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Map credits · Sri Lanka")
                .setMessage("Map data © OpenStreetMap contributors, Open Database License 1.0: https://www.openstreetmap.org/copyright\n\nCountry extract: " + SOURCE_PAGE
                        + "\n\nOnline tiles: OpenFreeMap, © OpenMapTiles: https://openmaptiles.org/"
                        + "\nLiberty and Dark styles adapted from https://github.com/hyperknot/openfreemap-styles"
                        + "\n\nThe saved map overview coastline is from Natural Earth (public domain). Routes use your saved pack, with no live traffic or recent closures. Follow road signs and restrictions.")
                .setNeutralButton("Style licenses", (d, w) -> styleNotices()).setPositiveButton("Done", null).show();
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) Linkify.addLinks(message, Linkify.WEB_URLS);
    }
    private void styleNotices() {
        StringBuilder content = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(getAssets().open("navigation/openfreemap-notices.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) content.append(line).append('\n');
        } catch (IOException unavailable) { toast("Could not read the bundled style notices."); return; }
        new AlertDialog.Builder(this).setTitle("OpenFreeMap style licenses").setMessage(content)
                .setPositiveButton("Done", null).show();
    }
    private static final String SOURCE_PAGE = "https://download.geofabrik.de/asia/sri-lanka.html";

    private void select(Place place, boolean from) {
        clearRoute(); notice = "";
        if (from) start = place; else destination = place;
        map.pins(start == null ? null : start.point, destination == null ? null : destination.point);
        map.center(place.point, true); render();
    }
    private void search(boolean from) {
        if (data == null || guiding || installing) return;
        EditText input = new EditText(this);
        input.setSingleLine(true); input.setHint("Place, address, or latitude, longitude");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        LinearLayout holder = column(); holder.setPadding(dp(21), dp(4), dp(21), dp(4)); holder.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(from ? "Starting point · Sri Lanka" : "Find a Sri Lanka destination")
                .setView(holder).setNegativeButton("Cancel", null).setPositiveButton("Search", null).create();
        if (from) dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "Use GPS", (d, w) -> {
            clearRoute(); start = null; map.pins(null, destination == null ? null : destination.point); render();
        });
        dialog.setOnShowListener(ignored -> {
            Runnable submit = () -> {
                String query = input.getText().toString().trim();
                if (query.isEmpty()) { input.setError("Enter a place, address or coordinates"); return; }
                dialog.dismiss(); results(query, from);
            };
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submit.run());
            input.setOnEditorActionListener((v, id, event) -> { if (id == EditorInfo.IME_ACTION_SEARCH) { submit.run(); return true; } return false; });
        });
        input.requestFocus();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }
    private void results(String query, boolean from) {
        LankaMap source = data;
        Point near = gpsFix != null && gpsFix.usable(SystemClock.elapsedRealtime()) ? gpsFix.point : start == null ? null : start.point;
        int ticket = ++placeJob;
        if (placeWork != null) placeWork.cancel(true);
        placeWork = LankaMapFiles.WORK.submit(() -> {
            List<Place> found = source.search(query, near);
            main.post(() -> {
                if (destroyed || !started || placeJob != ticket || data != source || guiding || installing) return;
                if (found.isEmpty()) {
                    new AlertDialog.Builder(this).setTitle("No Sri Lanka results")
                            .setMessage("Try the road or town name, add a town after a comma, enter coordinates (6.9271, 79.8612), or tap a road on the map."
                                    + (source.enhancedIndex ? " Only mapped addresses and places can be found." : " Refresh the map in Map data for the expanded search index."))
                            .setNegativeButton("Close", null).setPositiveButton("Try again", (d, w) -> search(from)).show();
                    return;
                }
                String[] names = new String[found.size()];
                for (int i = 0; i < names.length; i++) {
                    Place p = found.get(i);
                    names[i] = p.title + "\n" + p.kind() + " · " + (p.locality.isEmpty() ? "" : p.locality + " · ")
                            + (near == null ? coordinates(p.point) : distance(LankaRegion.meters(near, p.point)) + " away");
                }
                new AlertDialog.Builder(this).setTitle(from ? "Choose start" : "Choose destination")
                        .setItems(names, (d, which) -> select(found.get(which), from)).setNegativeButton("Cancel", null).show();
            });
        });
    }

    private static String coordinates(Point p) { return String.format(Locale.ROOT, "%.4f, %.4f", p.lat / 1e6, p.lon / 1e6); }
    private void locate() {
        if (live != null) { follow = true; map.center(live, true); return; }
        if (outside) { toast("Your GPS fix is outside the Sri Lanka map."); return; }
        if (!tracking.precise()) {
            boolean asked = getPreferences(MODE_PRIVATE).getBoolean("nav_gps", false);
            if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
                openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } else {
                getPreferences(MODE_PRIVATE).edit().putBoolean("nav_gps", true).apply();
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, GPS);
            }
        } else if (!tracking.providerEnabled()) openSettings(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        else toast("Waiting for a fresh GPS fix. Clear sky helps.");
    }
    private void openSettings(Intent action) {
        try { startActivity(action); }
        catch (RuntimeException unavailable) { toast("Open Android Settings and enable precise location for Vezel Drive Console."); }
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == GPS) tracking.refresh();
    }

    private void refreshFix() {
        if (!started) return;
        long now = SystemClock.elapsedRealtime();
        Fix sample = navFix(tracking.latestLocation());
        boolean fresh = sample != null && sample.fresh(now);
        outside = fresh && !sample.point.covered();
        gpsFix = fresh && !outside ? sample : null;
        live = gpsFix != null && gpsFix.accuracy <= 55 ? gpsFix.point : null;
        Point marker = live;
        if (navigation != null && !routing) {
            State was = navigation.state();
            navigation.update(gpsFix, now);
            State current = navigation.state();
            if (current == State.ON_ROUTE) {
                if (navigation.matchedPoint() != null) marker = navigation.matchedPoint();
                if (was == State.CHECKING || was == State.OFF_ROUTE) notice = "";
            }
            if (current == State.ARRIVED && was != current) keepScreen();
            if (current == State.OFF_ROUTE && now - reroutedAt >= 12_000) {
                reroutedAt = now; calculate(true, true);
            }
        }
        map.gps(marker, gpsFix == null ? -1 : gpsFix.bearing, follow);
        render();
    }

    private static Fix navFix(Location fix) {
        if (fix == null) return null;
        float speed = fix.hasSpeed() ? fix.getSpeed() : -1, bearingUncertainty = Float.NaN;
        if (Build.VERSION.SDK_INT >= 26) {
            if (fix.hasSpeedAccuracy() && fix.getSpeedAccuracyMetersPerSecond() > 3) speed = -1;
            if (fix.hasBearingAccuracy()) bearingUncertainty = fix.getBearingAccuracyDegrees();
        }
        return new Fix(Point.of(fix.getLatitude(), fix.getLongitude()), DriveTracking.fixTime(fix),
                fix.hasAccuracy() ? fix.getAccuracy() : -1, speed, fix.hasBearing() ? fix.getBearing() : -1, bearingUncertainty);
    }

    private void calculate(boolean navigate, boolean reroute) {
        if (data == null || destination == null || routing) return;
        boolean liveStart = navigate || start == null;
        long now = SystemClock.elapsedRealtime();
        Fix fix = gpsFix;
        if (liveStart && (fix == null || !fix.usable(now))) {
            if (fix != null) toast("GPS is not precise enough yet. Wait for a better fix, or set a start for preview.");
            else locate();
            return;
        }
        Point from = liveStart ? null : start.point;
        Place to = destination;
        LankaMap source = data;
        routing = true; notice = ""; int ticket = ++routeJob; render();
        routeWork = LankaMapFiles.WORK.submit(() -> {
            try {
                Route result = liveStart ? LankaRouter.routeFromGps(source, fix, to, now) : LankaRouter.routeToPlace(source, from, to);
                main.post(() -> {
                    if (destroyed || ticket != routeJob) return;
                    routing = false; route = result; guiding = navigate;
                    navigation = navigate ? new LankaGuidance(source, result, fix.time) : null;
                    follow = navigate;
                    if (!reroute) { reroutedAt = -30_000; sidebarScroll.scrollTo(0, 0); }
                    map.route(result);
                    if (!navigate) map.fit(result);
                    else if (live != null) map.center(live, true);
                    keepScreen();
                    if (started) refreshFix(); else render();
                });
            } catch (IOException | RuntimeException failure) {
                routeFailed(ticket, reroute, failure instanceof LankaRouter.NoRoute ? failure.getMessage() : "Could not calculate a route from the offline map.");
            } catch (OutOfMemoryError failure) { routeFailed(ticket, reroute, "Not enough memory for this route. Try a shorter drive."); }
        });
    }
    private void routeFailed(int ticket, boolean reroute, String reason) {
        main.post(() -> {
            if (destroyed || ticket != routeJob) return;
            routing = false;
            if (reroute) reroutedAt = SystemClock.elapsedRealtime() + 18_000;
            notice = reroute ? "Could not rejoin the route. " + reason : reason;
            render();
        });
    }
    private void clearRoute() {
        ++routeJob;
        if (routeWork != null) routeWork.cancel(true);
        route = null; navigation = null; routing = guiding = follow = false;
        map.route(null); keepScreen();
    }
    private void keepScreen() {
        if (started && guiding && navigation != null && navigation.state() != State.ARRIVED) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void steps() {
        if (route == null) return;
        ArrayList<String> options = new ArrayList<>();
        for (Step step : route.steps) options.add(distance(step.at) + "  ·  " + step.icon + "  " + step.instruction);
        new AlertDialog.Builder(this).setTitle("Shortest offline route · " + distance(route.meters)).setItems(options.toArray(new String[0]), null)
                .setPositiveButton("Close", null).show();
    }

    private void primary() {
        if (guiding) { clearRoute(); notice = "Guidance ended."; render(); return; }
        if (installing || loading || routing) return;
        if (data == null) askDownload();
        else if (destination == null) search(false);
        else if (route == null) calculate(false, false);
        else calculate(true, false);
    }
    private void secondary() {
        if (installing) { cancelInstall(); return; }
        if (loading || routing) return;
        if (data == null) chooseFile();
        else if (!guiding && route != null) steps();
        else if (!guiding && destination != null) { clearRoute(); destination = null; notice = ""; map.pins(start == null ? null : start.point, null); render(); }
    }
    private void render() {
        boolean ready = data != null, busy = installing || loading;
        State state = navigation == null ? State.WAITING : navigation.state();
        boolean arrived = state == State.ARRIVED;
        String followup = "";
        text(status, busy ? "PREPARING" : ready ? "●  OFFLINE ROUTES" : "LK  /  MAP SETUP");
        updateBasemap();
        visible(search, ready && !busy && !guiding && destination != null);
        visible(description, !guiding);
        visible(origin, ready && !busy && !guiding && route == null);
        visible(guidance, ready && (route != null || routing));
        visible(bar, busy);
        if (busy) { bar.setIndeterminate(progress < 0); if (progress >= 0) bar.setProgress(progress); }
        dataButton.setEnabled(!busy && !routing);
        locate.setEnabled(!busy);
        visible(primary, !busy);
        primary.setEnabled(!routing || guiding);
        visible(secondary, installing || (!loading && !guiding && (!ready || destination != null)));
        secondary.setEnabled(!routing);
        search.setEnabled(!routing); origin.setEnabled(!routing);
        if (busy) {
            text(kicker, "SRI LANKA / OFFLINE MAP"); text(title, "Preparing map");
            text(description, stage + (progress >= 0 ? " · " + progress + "%" : ""));
            text(secondary, "Cancel setup"); text(note, "Keep this screen open. Roads and place names are indexed locally.");
        } else if (!ready) {
            text(kicker, "OPENSTREETMAP / OFFLINE"); text(title, "Sri Lanka only");
            text(description, "Download once. Browse, search and navigate without internet.");
            text(primary, "Download Sri Lanka"); text(secondary, "Import .osm.pbf");
            text(note, notice.isEmpty() ? "About 140 MB to download · Wi-Fi recommended. Set up while parked." : notice);
        } else {
            text(kicker, guiding ? arrived ? "DESTINATION / NEARBY" : "OFFLINE / GPS GUIDANCE"
                    : route != null ? "SHORTEST OFFLINE ROUTE" : destination == null ? "ROUTE PLANNER" : "DESTINATION");
            text(title, destination == null ? "Where to?" : destination.title);
            text(description, destination == null ? "Find a mapped place or address, or tap a road."
                    : (destination.locality.isEmpty() ? "" : destination.locality + "\n") + "To: " + coordinates(destination.point));
            text(search, destination == null ? "Find destination" : "Change destination");
            text(origin, start == null ? "Set start for preview" : "From: " + start.title);
            text(primary, guiding ? "End guidance" : routing ? "Calculating route…" : route != null ? "Start GPS guidance" : destination != null ? "Preview route" : "Find destination");
            text(secondary, route == null ? "Clear destination" : "Route steps");
            String gps;
            if (!tracking.precise()) gps = "Tap GPS to grant precise location";
            else if (outside) gps = "GPS is outside Sri Lanka";
            else if (gpsFix == null) gps = "Waiting for a fresh GPS fix";
            else if (!gpsFix.usable(SystemClock.elapsedRealtime())) gps = guiding ? "Weak GPS signal · guidance paused" : "Waiting for a more precise GPS fix";
            else gps = "GPS ready";
            if (routing) { text(arrow, "↻"); text(metric, guiding ? "Recalculating offline…" : "Finding shortest route…"); }
            else if (route != null) {
                if (guiding) {
                    float traveled = navigation.traveled();
                    int nextIndex = route.nextIndex(traveled);
                    Step next = route.steps.get(nextIndex);
                    float until = next.at - traveled;
                    float speed = gpsFix == null ? -1 : gpsFix.speed;
                    text(arrow, arrived ? "●" : state == State.ON_ROUTE ? next.icon : "—");
                    if (arrived) text(metric, "Near your destination");
                    else if (state == State.WAITING) text(metric, gps);
                    else if (state == State.OFF_ROUTE) text(metric, "Off route · checking for a new route");
                    else if (state == State.CHECKING) text(metric, "Checking your position…");
                    else {
                        text(metric, (until <= LankaGuidance.turnLead(speed) ? "Now" : distance(until)) + " · " + next.instruction);
                        if (nextIndex + 1 < route.steps.size() - 1 && until < Math.max(75, speed * 6)) {
                            Step after = route.steps.get(nextIndex + 1);
                            if (after.at - next.at <= 90) followup = "Then · " + after.instruction;
                        }
                    }
                    gps = distance(route.meters - traveled) + " remaining · " + gps;
                } else {
                    text(arrow, "↗"); text(metric, distance(route.meters) + " · est. " + Math.max(1, Math.round(route.seconds / 60)) + " min");
                }
                if (route.endGap > 65) gps += "\nRoute ends " + distance(route.endGap) + " from the pin.";
            }
            text(note, notice.isEmpty() ? gps + (start == null || guiding ? "" : "\nPreview start: " + start.title) : notice);
        }
        text(then, followup); visible(then, !followup.isEmpty());
    }

    private void theme() {
        palette = ConsolePalette.forNight(lights.night());
        page.setBackgroundColor(palette.base);
        sidebar.setBackground(box(palette.panel, palette.edge, 11));
        guidance.setBackground(box(palette.goodBg, palette.goodEdge, 8));
        status.setBackground(box(palette.goodBg, palette.goodEdge, 6));
        layerBadge.setBackground(box(palette.panel, palette.edge, 6));
        for (TextView t : copy) t.setTextColor(palette.ink);
        for (TextView t : subdued) t.setTextColor(palette.muted);
        brand.setTextColor(palette.accent); kicker.setTextColor(palette.accent); status.setTextColor(palette.good); arrow.setTextColor(palette.good);
        for (Button b : controls) {
            boolean mainAction = b == primary;
            b.setTextColor(mainAction ? palette.selectedInk : palette.ink);
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4aca9173), box(mainAction ? palette.selected : palette.panel, mainAction ? palette.selectedEdge : palette.edge, 8), null));
        }
        map.night(lights.night());
    }
    private static String message(Exception e, String fallback) { return e.getMessage() == null ? fallback : e.getMessage(); }
    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }
    private static String distance(float meters) {
        if (meters < 1000) return Math.max(0, Math.round(meters / 10f) * 10) + " m";
        return String.format(Locale.ROOT, "%.1f km", meters / 1000);
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void add(LinearLayout group, View view, int width, int height, float weight) { group.addView(view, new LinearLayout.LayoutParams(width, height, weight)); }
    private void spaced(LinearLayout group, View view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); group.addView(view, p);
    }
    private TextView text(String value, float size, boolean bold) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setIncludeFontPadding(false); copy.add(t); return t;
    }
    private TextView quiet(String value, float size) { TextView t = text(value, size, false); subdued.add(t); return t; }
    private static void text(TextView t, String s) { if (!TextUtils.equals(t.getText(), s)) t.setText(s); }
    private static void visible(View v, boolean visible) { v.setVisibility(visible ? View.VISIBLE : View.GONE); }
    private Button control(String text, Runnable click) {
        Button b = new Button(this); b.setText(text); b.setTextSize(12); b.setAllCaps(false);
        b.setPadding(dp(6), dp(3), dp(6), dp(3)); b.setMinimumHeight(dp(44)); b.setMinHeight(dp(44)); b.setMinWidth(dp(44));
        b.setMaxLines(2); b.setEllipsize(TextUtils.TruncateAt.END); b.setOnClickListener(v -> click.run()); controls.add(b); return b;
    }
    private GradientDrawable box(int color, int edge, int corner) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(corner)); d.setStroke(dp(1), edge); return d;
    }
}
