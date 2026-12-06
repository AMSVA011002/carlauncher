package lk.vezel.console;

import android.content.Context;
import android.graphics.Canvas;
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

import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;

/** Read-only north-up glance map. It never fetches tiles, computes routes, or owns a GPS subscription. */
final class DashboardMap {
    static final int LEFT = 20, TOP = 79, RIGHT = 1004, BOTTOM = 518;
    static final double ZOOM = .035;
    private static final double SCALE_X = ZOOM * LankaRegion.LONGITUDE_SCALE;
    private static final int CX = 512, CY = 310, MAX_LABELS = 11;
    private static final Point SAMPLE_CENTER = new Point(6_804_400, 79_890_300), SAMPLE_PIN = new Point(6_803_970, 79_890_270);
    private static final float[] WIDTH = {5.7f, 4.8f, 3.8f, 3.4f, 3f, 1.65f, 1.15f};
    private static final int[] DAY = {0xffd99e5e, 0xffd99e5e, 0xffe5b672, 0xffedc891, 0xffedc891, 0xfffffaf1, 0xffe3dacc},
            NIGHT = {0xffd29b61, 0xffd29b61, 0xffa57c5c, 0xff8f6a51, 0xff8f6a51, 0xff44414b, 0xff2a282f};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path arrow = new Path();
    private final Path[] sample = paths(), live = paths();
    private final List<Label> sampleLabels = new ArrayList<>(MAX_LABELS), liveLabels = new ArrayList<>(MAX_LABELS);
    private LankaMap map;
    private Point center, fix;
    private int bearing;
    private boolean sampleReady, dirty;

    DashboardMap(Context context) {
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); paint.setTextSize(10);
        paint.setTextAlign(Paint.Align.CENTER);
        arrow.moveTo(0, -7); arrow.lineTo(5, 5); arrow.lineTo(0, 2); arrow.lineTo(-5, 5); arrow.close();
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
                        vertex(sample[layer], x(point.getInt(1), SAMPLE_CENTER), y(point.getInt(0), SAMPLE_CENTER), j == 0);
                    }
                    if (points.length() > 1 && sampleLabels.size() < MAX_LABELS) {
                        JSONArray middle = points.getJSONArray(points.length() / 2);
                        label(sampleLabels, road.getString(1), x(middle.getInt(1), SAMPLE_CENTER), y(middle.getInt(0), SAMPLE_CENTER));
                    }
                }
            }
            sampleReady = roads.length() > 0;
        } catch (IOException | JSONException ignored) { /* A missing preview does not stop the launcher. */ }
    }

    void map(LankaMap value) {
        map = value;
        center = null; fix = null;
        for (Path path : live) path.rewind();
        liveLabels.clear();
        dirty = false;
    }

    void position(Point value, int heading) {
        fix = map == null ? null : value;
        bearing = heading;
        // Hold a stale viewport in place but do not draw a marker for an expired fix.
        if (fix != null && (center == null || LankaRegion.meters(center, fix) > 120)) {
            center = fix;
            dirty = true;
        }
    }

    boolean liveView() { return center != null; }
    boolean hasFix() { return fix != null; }
    boolean hasMap() { return map != null; }
    boolean sampleReady() { return sampleReady; }

    void draw(Canvas canvas, boolean night) {
        if (dirty && center != null) rebuild();
        int ground = night ? 0xff151419 : 0xffeee8dd;
        int casing = night ? 0xff242129 : 0xffc9bcae;
        int[] colors = night ? NIGHT : DAY;
        paint.setStyle(Paint.Style.FILL); paint.setColor(ground);
        canvas.drawRect(LEFT, TOP, RIGHT, BOTTOM, paint);
        Path[] roads = center == null ? sample : live;
        if (center != null || sampleReady) {
            paint.setStyle(Paint.Style.STROKE);
            for (int i = roads.length - 1; i >= 0; i--) {
                paint.setColor(casing); paint.setStrokeWidth(WIDTH[i] + 1.8f); canvas.drawPath(roads[i], paint);
                paint.setColor(colors[i]); paint.setStrokeWidth(WIDTH[i]); canvas.drawPath(roads[i], paint);
            }
        }
        for (Label name : center == null ? sampleLabels : liveLabels) {
            paint.setStyle(Paint.Style.STROKE); paint.setColor(ground); paint.setStrokeWidth(3);
            canvas.drawText(name.text, name.x, name.y, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(night ? 0xffd5c9c7 : 0xff534f51);
            canvas.drawText(name.text, name.x, name.y, paint);
        }
        Point point = center == null && sampleReady ? SAMPLE_PIN : fix;
        if (point == null) return;
        Point origin = center == null ? SAMPLE_CENTER : center;
        float x = x(point.lon, origin), y = y(point.lat, origin);
        int ink = night ? 0xffedb478 : 0xff955e37;
        paint.setStyle(Paint.Style.FILL); paint.setColor((ink & 0xffffff) | 0x31000000); canvas.drawCircle(x, y, 21, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor((ink & 0xffffff) | 0x79000000); canvas.drawCircle(x, y, 21, paint);
        paint.setStyle(Paint.Style.FILL); paint.setColor(ground); canvas.drawCircle(x, y, 10.5f, paint);
        paint.setColor(ink); canvas.drawCircle(x, y, 8.5f, paint);
        paint.setColor(night ? 0xff311d17 : 0xfffff8e9);
        if (center != null && bearing >= 0) {
            canvas.save(); canvas.translate(x, y); canvas.rotate(bearing); canvas.drawPath(arrow, paint); canvas.restore();
        } else canvas.drawCircle(x, y, 2.7f, paint);
    }

    private void rebuild() {
        dirty = false;
        for (Path path : live) path.rewind();
        liveLabels.clear();
        int halfX = (int) ((RIGHT - LEFT) / (2 * SCALE_X)) + 100;
        int north = center.lat + (int) ((CY - TOP) / ZOOM) + 100, south = center.lat - (int) ((BOTTOM - CY) / ZOOM) - 100;
        int[] limit = {12_000};
        map.viewport(south, center.lon - halfX, north, center.lon + halfX, 6, edge -> {
            int count = map.shapeCount(edge);
            if (limit[0] < count) return;
            limit[0] -= count;
            Path path = live[map.category(edge)];
            for (int j = 0; j < count; j++) vertex(path, x(map.lon(edge, j), center), y(map.lat(edge, j), center), j == 0);
            if (liveLabels.size() < MAX_LABELS) label(liveLabels, map.roadName(edge),
                    x(map.lon(edge, count / 2), center), y(map.lat(edge, count / 2), center));
        });
    }

    private void label(List<Label> to, String text, float x, float y) {
        if (text.isEmpty() || y < 168 || y > 443 || (Math.abs(x - CX) < 66 && Math.abs(y - CY) < 27)) return;
        float half = paint.measureText(text) / 2 + 5;
        if (x - half < 273 || x + half > 768) return;
        for (Label previous : to) if (previous.text.equals(text) || (Math.abs(x - previous.x) < 105 && Math.abs(y - previous.y) < 29)) return;
        to.add(new Label(text, x, y - 7));
    }

    private static Path[] paths() { Path[] paths = new Path[7]; for (int i = 0; i < paths.length; i++) paths[i] = new Path(); return paths; }
    private static float x(int lon, Point center) { return (float) (CX + (lon - center.lon) * SCALE_X); }
    private static float y(int lat, Point center) { return (float) (CY - (lat - center.lat) * ZOOM); }
    private static void vertex(Path path, float x, float y, boolean move) { if (move) path.moveTo(x, y); else path.lineTo(x, y); }
    private static final class Label {
        final String text;
        final float x, y;
        Label(String text, float x, float y) { this.text = text; this.x = x; this.y = y; }
    }
}
