package lk.vezel.console;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion.Point;

import static lk.vezel.console.DashboardCamera.*;

/** Read-only follow map. It never fetches tiles, computes routes, or owns a GPS subscription. */
final class DashboardMap {
    private static final int MAX_LABELS = 11, LABEL_CANDIDATES = 96, MAX_ROAD_POINTS = 12_000;
    private static final Point SAMPLE_CENTER = new Point(6_804_400, 79_890_300), SAMPLE_PIN = new Point(6_803_970, 79_890_270);
    private static final float[] WIDTH = {5.7f, 4.8f, 3.8f, 3.4f, 3f, 1.65f, 1.15f};
    private static final int[] DAY = {0xffd99e5e, 0xffd99e5e, 0xffe5b672, 0xffedc891, 0xffedc891, 0xfffffaf1, 0xffe3dacc},
            NIGHT = {0xffd29b61, 0xffd29b61, 0xffa57c5c, 0xff8f6a51, 0xff8f6a51, 0xff44414b, 0xff2a282f};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path arrow = new Path();
    private final DashboardCamera camera = new DashboardCamera();
    private final Matrix roadFrame = new Matrix();
    private final Path[] sample = paths(), live = paths();
    private final List<Label> sampleLabels = new ArrayList<>(), liveLabels = new ArrayList<>();
    private final Label[] usedLabels = new Label[MAX_LABELS];
    private final float[] usedPositions = new float[MAX_LABELS * 2], xy = new float[2];
    private LankaMap map;
    private Point roadOrigin;
    private String coordinates = "";
    private boolean sampleReady;

    DashboardMap(Context context) {
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); paint.setTextSize(10);
        paint.setTextAlign(Paint.Align.CENTER);
        arrow.moveTo(0, -11); arrow.lineTo(7, 8); arrow.lineTo(0, 4); arrow.lineTo(-7, 8); arrow.close();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("navigation/katubedda-demo.json"), StandardCharsets.UTF_8))) {
            char[] part = new char[4096]; StringBuilder content = new StringBuilder();
            for (int n; (n = reader.read(part)) != -1;) {
                if (content.length() + n > 65_536) throw new IOException("Sample too large");
                content.append(part, 0, n);
            }
            JSONArray roads = new JSONObject(content.toString()).getJSONArray("roads");
            for (int layer = 0; layer < sample.length; layer++) {
                for (int i = 0; i < roads.length(); i++) {
                    JSONArray road = roads.getJSONArray(i);
                    if (road.getInt(0) != layer) continue;
                    JSONArray points = road.getJSONArray(2);
                    for (int j = 0; j < points.length(); j++) {
                        JSONArray point = points.getJSONArray(j);
                        vertex(sample[layer], X + east(point.getInt(1), SAMPLE_CENTER, SAMPLE_ZOOM),
                                Y + south(point.getInt(0), SAMPLE_CENTER, SAMPLE_ZOOM), j == 0);
                    }
                    if (points.length() > 1) {
                        JSONArray middle = points.getJSONArray(points.length() / 2);
                        collect(sampleLabels, road.getString(1), X + east(middle.getInt(1), SAMPLE_CENTER, SAMPLE_ZOOM),
                                Y + south(middle.getInt(0), SAMPLE_CENTER, SAMPLE_ZOOM));
                    }
                }
            }
            sampleReady = roads.length() > 0;
        } catch (IOException | JSONException ignored) { /* A missing preview does not stop the launcher. */ }
    }

    void map(LankaMap value) {
        map = value;
        roadOrigin = null;
        for (Path path : live) path.rewind();
        liveLabels.clear();
    }

    void clear() {
        map(null);
        camera.clear();
        coordinates = "";
    }

    void position(Point value, int heading) {
        Point before = camera.center();
        camera.position(value, heading);
        if (value != null && (before == null || before.lat != value.lat || before.lon != value.lon)) {
            coordinates = String.format(Locale.ROOT, "%.5f, %.5f", value.lat / 1e6, value.lon / 1e6);
        }
    }

    boolean followView() { return camera.center() != null; }
    boolean hasFix() { return camera.hasFix(); }
    boolean inCoverage() { return followView() && camera.center().covered(); }
    boolean savedRoads() { return map != null && inCoverage(); }
    boolean sampleReady() { return sampleReady; }
    String coordinates() { return hasFix() ? coordinates : ""; }
    double zoom() { return camera.zoom(); }
    int scaleMeters() { return camera.scaleMeters(); }
    float rotation() { return camera.rotation(); }
    static int gpsBlue(boolean night) { return night ? 0xff5aaaff : 0xff176ec7; }

    void draw(Canvas canvas, boolean night) {
        int ground = night ? 0xff151419 : 0xffeee8dd;
        int casing = night ? 0xff242129 : 0xffc9bcae;
        int ink = night ? 0xffd5c9c7 : 0xff534f51;
        int[] colors = night ? NIGHT : DAY;
        fill(ground); canvas.drawRect(LEFT, TOP, RIGHT, BOTTOM, paint);
        if (savedRoads()) {
            if (camera.needsRoads(roadOrigin)) rebuild();
            roadFrame.setRotate(camera.rotation(), X, Y);
            roadFrame.preTranslate(camera.dx(roadOrigin), camera.dy(roadOrigin));
            canvas.save(); canvas.concat(roadFrame);
            drawRoads(canvas, live, casing, colors);
            canvas.restore();
            drawLabels(canvas, liveLabels, roadFrame, ground, ink);
        } else if (!followView() && sampleReady) {
            drawRoads(canvas, sample, casing, colors);
            drawLabels(canvas, sampleLabels, null, ground, ink);
            drawSamplePin(canvas, night, ground);
        }
        if (camera.hasFix()) drawLivePosition(canvas, night);
    }

    private void drawRoads(Canvas c, Path[] roads, int casing, int[] colors) {
        for (int i = roads.length - 1; i >= 0; i--) {
            stroke(casing, WIDTH[i] + 1.8f); c.drawPath(roads[i], paint);
            stroke(colors[i], WIDTH[i]); c.drawPath(roads[i], paint);
        }
    }

    private void drawLabels(Canvas c, List<Label> candidates, Matrix frame, int ground, int ink) {
        int count = 0;
        for (Label label : candidates) {
            xy[0] = label.x; xy[1] = label.y;
            if (frame != null) frame.mapPoints(xy);
            float x = xy[0], y = xy[1];
            if (x - label.half < 273 || x + label.half > 768 || y < 168 || y > 443
                    || (Math.abs(x - X) < label.half + 25 && Math.abs(y - Y) < 30)) continue;
            boolean used = false;
            for (int i = 0; i < count && !used; i++) {
                used = usedLabels[i].text.equals(label.text)
                        || (Math.abs(x - usedPositions[i * 2]) < label.half + usedLabels[i].half
                        && Math.abs(y - usedPositions[i * 2 + 1]) < 26);
            }
            if (used) continue;
            usedLabels[count] = label; usedPositions[count * 2] = x; usedPositions[count * 2 + 1] = y;
            stroke(ground, 3); c.drawText(label.text, x, y - 7, paint);
            fill(ink); c.drawText(label.text, x, y - 7, paint);
            if (++count == MAX_LABELS) break;
        }
    }

    private void drawSamplePin(Canvas c, boolean night, int ground) {
        float x = X + east(SAMPLE_PIN.lon, SAMPLE_CENTER, SAMPLE_ZOOM), y = Y + south(SAMPLE_PIN.lat, SAMPLE_CENTER, SAMPLE_ZOOM);
        int ink = night ? 0xffedb478 : 0xff955e37;
        fill((ink & 0xffffff) | 0x31000000); c.drawCircle(x, y, 21, paint);
        stroke((ink & 0xffffff) | 0x79000000, 1); c.drawCircle(x, y, 21, paint);
        fill(ground); c.drawCircle(x, y, 10.5f, paint);
        fill(ink); c.drawCircle(x, y, 8.5f, paint);
        fill(night ? 0xff311d17 : 0xfffff8e9); c.drawCircle(x, y, 2.7f, paint);
    }

    private void drawLivePosition(Canvas c, boolean night) {
        int blue = gpsBlue(night), rim = 0xfff7fbff;
        fill((blue & 0xffffff) | 0x30000000); c.drawCircle(X, Y, 21, paint);
        if (camera.hasCourse()) {
            // The roads turn; the vehicle arrow stays upright in the direction of travel.
            c.save(); c.translate(X, Y);
            fill(blue); c.drawPath(arrow, paint);
            stroke(rim, 2.4f); c.drawPath(arrow, paint);
            c.restore();
        } else {
            fill(rim); c.drawCircle(X, Y, 9, paint);
            fill(blue); c.drawCircle(X, Y, 7, paint);
        }
    }

    private void rebuild() {
        Point origin = roadOrigin = camera.center();
        for (Path path : live) path.rewind();
        liveLabels.clear();
        int[] remaining = {MAX_ROAD_POINTS};
        map.viewport(origin.lat - QUERY_LAT, origin.lon - QUERY_LON, origin.lat + QUERY_LAT, origin.lon + QUERY_LON, 6, edge -> {
            int count = map.shapeCount(edge);
            if (remaining[0] < count) return;
            remaining[0] -= count;
            Path path = live[map.category(edge)];
            for (int j = 0; j < count; j++) vertex(path, X + east(map.lon(edge, j), origin, FOLLOW_ZOOM),
                    Y + south(map.lat(edge, j), origin, FOLLOW_ZOOM), j == 0);
            collect(liveLabels, map.roadName(edge), X + east(map.lon(edge, count / 2), origin, FOLLOW_ZOOM),
                    Y + south(map.lat(edge, count / 2), origin, FOLLOW_ZOOM));
        });
    }

    private void collect(List<Label> to, String text, float x, float y) {
        if (to.size() < LABEL_CANDIDATES && !text.isEmpty()) to.add(new Label(text, x, y, paint.measureText(text) / 2 + 5));
    }

    private void fill(int color) { paint.setStyle(Paint.Style.FILL); paint.setColor(color); }
    private void stroke(int color, float width) { paint.setStyle(Paint.Style.STROKE); paint.setColor(color); paint.setStrokeWidth(width); }
    private static Path[] paths() { Path[] paths = new Path[7]; for (int i = 0; i < paths.length; i++) paths[i] = new Path(); return paths; }
    private static void vertex(Path path, float x, float y, boolean move) { if (move) path.moveTo(x, y); else path.lineTo(x, y); }
    private static final class Label {
        final String text;
        final float x, y, half;
        Label(String text, float x, float y, float half) { this.text = text; this.x = x; this.y = y; this.half = half; }
    }
}
