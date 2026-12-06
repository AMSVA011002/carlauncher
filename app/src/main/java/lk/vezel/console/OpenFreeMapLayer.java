package lk.vezel.console;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.net.ssl.HttpsURLConnection;

import lk.vezel.console.basemap.OpenFreeMapTile;
import lk.vezel.console.basemap.OpenFreeMapTile.Layer;
import lk.vezel.console.basemap.OpenFreeMapTile.Tile;
import lk.vezel.console.nav.LankaRegion;

/** Display only. One worker, a small RAM cache, and no dependency on a GPU map SDK. */
final class OpenFreeMapLayer {
    enum State { SAVED, LOADING, ONLINE, UNAVAILABLE }
    private static final int CACHE_LIMIT = OpenFreeMapTile.MAX_VISIBLE + 4;
    private static final int CONNECT_MS = 4_000, READ_MS = 5_000, TRANSFER_MS = 12_000;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Layer[] LAYERS = Layer.values();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable redraw;
    private final Runnable request = this::loadNext;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LinkedHashMap<Tile, Shapes> cache = new LinkedHashMap<>();
    private final Style day, night;
    private List<Tile> viewport = Collections.emptyList();
    private boolean active;
    private int generation, failures;
    private long retryAt;
    private Future<?> pending;

    OpenFreeMapLayer(Context context, Runnable redraw) {
        this.redraw = redraw;
        Style light = null, dark = null;
        try (InputStream file = context.getAssets().open("navigation/openfreemap-style.properties")) {
            Properties colors = new Properties(); colors.load(file);
            light = new Style(colors, "day."); dark = new Style(colors, "night.");
        } catch (IOException | IllegalArgumentException ignored) { /* Missing styles never break the saved map. */ }
        day = light; night = dark;
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
    }

    boolean active(boolean use) {
        if (active == use) return false;
        active = use;
        if (!use) {
            generation++;
            if (pending != null) pending.cancel(true);
            pending = null; main.removeCallbacks(request); cache.clear(); retryAt = 0; failures = 0;
            viewport = Collections.emptyList();
        }
        return true;
    }

    boolean active() { return active; }

    void viewport(List<Tile> keys) {
        if (!active || keys.equals(viewport)) return;
        viewport = keys;
        main.removeCallbacks(request);
        if (!keys.isEmpty()) main.postDelayed(request, 190);
        redraw.run();
    }

    State state() {
        if (!active) return State.SAVED;
        if (day == null || night == null) return State.UNAVAILABLE;
        if (!viewport.isEmpty()) {
            boolean hasDetail = false;
            for (Tile t : viewport) {
                Shapes shapes = cache.get(t);
                if (shapes == null) return retryAt > 0 ? State.UNAVAILABLE : State.LOADING;
                hasDetail |= shapes.hasGeometry;
            }
            return hasDetail ? State.ONLINE : State.UNAVAILABLE;
        }
        return State.LOADING;
    }

    boolean coversViewport() {
        for (Tile t : viewport) {
            Shapes tile = cache.get(t);
            if (tile == null || !tile.hasGeometry) return false;
        }
        return !viewport.isEmpty();
    }

    int ground(boolean dark) { return (dark ? night : day).ground; }
    int water(boolean dark) { return (dark ? night : day).color[Layer.WATER.ordinal()]; }

    private void loadNext() {
        if (!active || day == null || night == null || pending != null) return;
        Tile missing = null;
        for (Tile t : viewport) if (!cache.containsKey(t)) { missing = t; break; }
        if (missing == null) return;
        long wait = retryAt - SystemClock.elapsedRealtime();
        if (wait > 0) { main.postDelayed(request, wait); return; }
        Tile tile = missing;
        int ticket = generation;
        pending = WORK.submit(() -> {
            Shapes shapes;
            try { shapes = fetch(tile); }
            catch (IOException | RuntimeException | OutOfMemoryError e) { shapes = null; }
            Shapes result = shapes;
            if (!Thread.currentThread().isInterrupted()) main.post(() -> finished(ticket, tile, result));
        });
    }

    private void finished(int ticket, Tile tile, Shapes shapes) {
        if (!active || ticket != generation) return;
        pending = null;
        if (shapes != null) {
            retryAt = 0; failures = 0;
            cache.put(tile, shapes);
            if (cache.size() > CACHE_LIMIT) {
                Iterator<Tile> candidates = cache.keySet().iterator();
                while (candidates.hasNext()) if (!viewport.contains(candidates.next())) { candidates.remove(); break; }
            }
        } else if (viewport.contains(tile)) {
            retryAt = SystemClock.elapsedRealtime() + Math.min(300_000, 30_000L << Math.min(4, failures++));
        }
        redraw.run();
        main.removeCallbacks(request);
        main.post(request);
    }

    private static Shapes fetch(Tile tile) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + TRANSFER_MS;
        HttpsURLConnection con = (HttpsURLConnection) new URL(tile.url()).openConnection();
        con.setInstanceFollowRedirects(false);
        con.setUseCaches(false);
        con.setConnectTimeout(CONNECT_MS); con.setReadTimeout(READ_MS);
        con.setRequestProperty("User-Agent", "VezelDriveConsole/tiles (Sri Lanka basemap)");
        con.setRequestProperty("Accept-Encoding", "gzip");
        try {
            checkTransfer(deadline);
            int status = con.getResponseCode();
            if (status != 200 && status != 204) throw new IOException("OpenFreeMap tile unavailable");
            Shapes result = new Shapes(tile);
            if (status == 200) try (InputStream input = con.getInputStream()) {
                // A socket read timeout only limits idle time. Also bound a steadily trickling body.
                OpenFreeMapTile.read(new FilterInputStream(input) {
                    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                        checkTransfer(deadline);
                        return in.read(buffer, offset, length);
                    }
                }, result);
            }
            return result;
        } finally { con.disconnect(); }
    }

    private static void checkTransfer(long deadline) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || SystemClock.elapsedRealtime() >= deadline) {
            throw new InterruptedIOException("Map tile request cancelled or timed out");
        }
    }

    /** Draw only a complete viewport: during slow or failed requests the saved map is always usable. */
    void draw(Canvas canvas, float cx, float cy, double lat, double lon, double zoom, float density, boolean dark, Path region) {
        if (state() != State.ONLINE) return;
        Style style = dark ? night : day;
        float scaleY = (float) zoom, scaleX = (float) (zoom * LankaRegion.LONGITUDE_SCALE);
        canvas.save(); canvas.clipPath(region);
        for (Tile key : viewport) {
            Shapes tile = cache.get(key);
            if (!tile.hasGeometry) continue;
            float left = (float) (cx + (tile.west - lon) * scaleX);
            float top = (float) (cy + (lat - tile.north) * scaleY);
            float right = (float) (cx + (tile.east - lon) * scaleX);
            float bottom = (float) (cy + (lat - tile.south) * scaleY);
            canvas.save(); canvas.clipRect(left, top, right, bottom);
            canvas.drawColor(style.ground);
            canvas.translate(left, top); canvas.scale(scaleX, scaleY);
            float dp = density / scaleY;
            for (Layer layer : LAYERS) {
                Path path = tile.paths[layer.ordinal()];
                if (path == null) continue;
                int color = style.color[layer.ordinal()];
                if (layer.area()) {
                    paint.setStyle(Paint.Style.FILL); paint.setColor(color); canvas.drawPath(path, paint);
                } else {
                    float width = dp * lineWidth(layer, key.z);
                    paint.setStyle(Paint.Style.STROKE);
                    if (layer.road()) {
                        paint.setColor(layer.ordinal() >= Layer.PRIMARY.ordinal() ? style.majorCasing : style.casing);
                        paint.setStrokeWidth(width + dp * .9f); canvas.drawPath(path, paint);
                    }
                    paint.setStrokeWidth(width); paint.setColor(color); canvas.drawPath(path, paint);
                }
            }
            canvas.restore();
        }
        canvas.restore();
    }

    private static float lineWidth(Layer layer, int zoom) {
        float detail = Math.max(0, Math.min(5, zoom - 9));
        switch (layer) {
            case MOTORWAY: return 2.0f + .48f * detail;
            case PRIMARY: return 1.55f + .45f * detail;
            case REGIONAL: return 1.2f + .35f * detail;
            case LOCAL: return .8f + .31f * detail;
            case RIVER: return .9f + .21f * detail;
            default: return .8f;
        }
    }

    private static final class Style {
        final int[] color = new int[LAYERS.length];
        final int ground, casing, majorCasing;
        Style(Properties colors, String prefix) {
            ground = shade(colors, prefix + "ground"); casing = shade(colors, prefix + "casing");
            majorCasing = shade(colors, prefix + "major_casing");
            for (Layer layer : LAYERS) color[layer.ordinal()] = shade(colors, prefix + layer.name().toLowerCase(Locale.ROOT));
        }
        private static int shade(Properties colors, String key) {
            String value = colors.getProperty(key);
            if (value == null) throw new IllegalArgumentException("Missing basemap color: " + key);
            return Color.parseColor(value);
        }
    }

    private static final class Shapes implements OpenFreeMapTile.Geometry {
        final Tile tile;
        final double west, east, north, south;
        final Path[] paths = new Path[LAYERS.length];
        boolean hasGeometry;
        Shapes(Tile tile) {
            this.tile = tile; west = tile.lon(0); east = tile.lon(1); north = tile.lat(0); south = tile.lat(1);
        }
        @Override public void move(Layer layer, int extent, int x, int y) {
            int i = layer.ordinal();
            if (paths[i] == null) paths[i] = new Path();
            paths[i].moveTo(x(x, extent), y(y, extent));
            hasGeometry = true;
        }
        @Override public void line(Layer layer, int extent, int x, int y) { paths[layer.ordinal()].lineTo(x(x, extent), y(y, extent)); }
        @Override public void close(Layer layer) { paths[layer.ordinal()].close(); }
        private float x(int x, int extent) { return (float) ((east - west) * x / extent); }
        private float y(int y, int extent) { return (float) (north - tile.lat(y / (double) extent)); }
    }
}
