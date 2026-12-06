package lk.vezel.console;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import lk.vezel.console.basemap.OpenFreeMapTile;
import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter.Route;

/** Native Canvas map; the optional online display never supplies navigation data. */
final class LankaMapView extends View {
    interface Events { void pin(Point point); void moved(); void basemapChanged(); }
    private static final double LON_SCALE = LankaRegion.LONGITUDE_SCALE;
    private final Events events;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path = new Path(), coast = new Path(), routePath = new Path(), region = new Path();
    private final Point[] clipRing = LankaRegion.clipRing();
    private final OpenFreeMapLayer online;
    private final Path[] roads = new Path[7];
    private final List<Point[]> outline = new ArrayList<>();
    private final RectF[] occupied = new RectF[52];
    private int labels;
    private final GestureDetector gesture;
    private final ScaleGestureDetector scaleGesture;
    private final float density;
    private double lat = 7_875_000, lon = 80_700_000, zoom;
    private boolean night, dirty = true, overview = true, multiTouch;
    private float bearing = -1;
    private LankaMap map;
    private LankaMap.Place[] towns = new LankaMap.Place[0];
    private Point gps, pin, origin;
    private Route route;

    LankaMapView(Context context, Events events) {
        super(context);
        this.events = events;
        density = context.getResources().getDisplayMetrics().density;
        online = new OpenFreeMapLayer(context, () -> { invalidate(); events.basemapChanged(); });
        for (int i = 0; i < roads.length; i++) roads[i] = new Path();
        for (int i = 0; i < occupied.length; i++) occupied[i] = new RectF();
        setContentDescription("Sri Lanka map, north up. Drag to pan. Use zoom controls or search for a destination.");
        setClickable(true);
        readOutline();
        gesture = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
                if (multiTouch || zoom <= 0) return false;
                events.moved(); overview = false;
                lon += dx / (zoom * LON_SCALE); lat -= dy / zoom; changed(); return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (multiTouch || map == null || zoom <= 0) return false;
                performClick(); events.pin(pointAt(e.getX(), e.getY())); return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) { changeZoom(2.0, e.getX(), e.getY()); return true; }
        });
        scaleGesture = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                changeZoom(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY()); return true;
            }
        });
        scaleGesture.setQuickScaleEnabled(false);
    }

    private void readOutline() {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(getContext().getAssets().open("navigation/sri-lanka-outline.txt"), StandardCharsets.UTF_8))) {
            List<Point> points = new ArrayList<>();
            for (String line; (line = input.readLine()) != null;) {
                if (line.startsWith("#")) continue;
                if (line.isEmpty()) {
                    if (points.size() > 2) outline.add(points.toArray(new Point[0]));
                    points.clear(); continue;
                }
                String[] values = line.split(",");
                Point p = Point.of(Double.parseDouble(values[0]), Double.parseDouble(values[1]));
                if (p != null) points.add(p);
            }
            if (points.size() > 2) outline.add(points.toArray(new Point[0]));
        } catch (IOException | RuntimeException ignored) { /* The roads don't depend on the overview coastline. */ }
    }

    void map(LankaMap value) { map = value; towns = value == null ? new LankaMap.Place[0] : value.settlements(); changed(); }
    void night(boolean value) { night = value; invalidate(); }
    void onlineDetail(boolean enabled) { if (online.active(enabled)) changed(); }
    OpenFreeMapLayer.State basemapState() { return online.state(); }
    void pins(Point start, Point end) { origin = start; pin = end; invalidate(); }
    void route(Route value) { route = value; changed(); }
    void gps(Point value, float heading, boolean follow) {
        bearing = heading;
        gps = value;
        if (follow && gps != null) {
            if (zoom < .0015 * density) center(gps, true);
            else if (Math.abs(x(gps.lon) - getWidth() / 2f) > density * 10 || Math.abs(y(gps.lat) - getHeight() / 2f) > density * 10) center(gps, false);
        }
        invalidate();
    }
    void center(Point point, boolean detail) {
        overview = false; lat = point.lat; lon = point.lon;
        if (detail) zoom = Math.max(zoom, .003 * density);
        changed();
    }
    void island() {
        overview = true; lat = 7_875_000; lon = 80_700_000;
        zoom = Math.min(getHeight() / 4_420_000d, getWidth() / 3_200_000d); changed();
    }
    void fit(Route shown) {
        if (shown == null || getWidth() <= 0 || getHeight() <= 0) return;
        overview = false;
        Point first = shown.point(0);
        int south = first.lat, north = first.lat, west = first.lon, east = first.lon;
        for (int i = 1; i < shown.size(); i++) {
            Point p = shown.point(i);
            south = Math.min(p.lat, south); north = Math.max(p.lat, north);
            west = Math.min(p.lon, west); east = Math.max(p.lon, east);
        }
        lat = (south + north) / 2d; lon = (west + east) / 2d;
        zoom = Math.min(.009 * density, Math.min(getWidth() * .73 / Math.max(1, (east - west) * LON_SCALE), getHeight() * .73 / Math.max(1, north - south)));
        changed();
    }

    void zoom(double factor) { changeZoom(factor, getWidth() / 2f, getHeight() / 2f); }
    private void changeZoom(double factor, float x, float y) {
        if (zoom <= 0) return;
        double minimum = Math.min(getHeight() / 4_500_000d, getWidth() / 3_800_000d);
        double next = LankaMapScale.clampZoom(zoom * factor, minimum, density);
        if (next == zoom) return;
        events.moved(); overview = false;
        // Keep the geographic point under a pinch or double tap in place without rounding to a pin.
        double difference = 1 / zoom - 1 / next;
        lon += (x - getWidth() / 2d) * difference / LON_SCALE;
        lat -= (y - getHeight() / 2d) * difference;
        zoom = next;
        changed();
    }
    private void changed() {
        lat = Math.max(LankaRegion.SOUTH, Math.min(LankaRegion.NORTH, lat));
        lon = Math.max(LankaRegion.WEST, Math.min(LankaRegion.EAST, lon));
        dirty = true; invalidate();
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { if (overview) island(); else changed(); }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) multiTouch = false;
        if (e.getPointerCount() > 1) multiTouch = true;
        scaleGesture.onTouchEvent(e); gesture.onTouchEvent(e); return true;
    }
    @Override public boolean performClick() { return super.performClick(); }
    private float x(int value) { return (float) (getWidth() / 2d + (value - lon) * zoom * LON_SCALE); }
    private float y(int value) { return (float) (getHeight() / 2d - (value - lat) * zoom); }
    private Point pointAt(float x, float y) {
        return new Point((int) (lat - (y - getHeight() / 2d) / zoom), (int) (lon + (x - getWidth() / 2d) / (zoom * LON_SCALE)));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (zoom <= 0) return;
        if (dirty) rebuild();
        boolean detailed = online.state() == OpenFreeMapLayer.State.ONLINE;
        canvas.drawColor(detailed ? online.water(night) : night ? 0xff182532 : 0xffd3e5eb);
        fill(detailed ? online.ground(night) : night ? 0xff242e2c : 0xffe5ecdf); canvas.drawPath(coast, p);
        if (!detailed) { stroke(night ? 0xff3e5759 : 0xffa5c8c9, 1.3f); canvas.drawPath(coast, p); }
        if (map != null && (!detailed || !online.coversViewport())) {
            for (int i = roads.length - 1; i >= 0; i--) {
                float width = roadWidth(i);
                stroke(night ? 0xff20272a : 0xffb9c2b7, width + 1.25f); canvas.drawPath(roads[i], p);
                int color = i <= 1 ? (night ? 0xffcd9763 : 0xffdfaf70) : i <= 3 ? (night ? 0xff857a6a : 0xfffbebc8)
                        : night ? 0xff536263 : Color.WHITE;
                stroke(color, width); canvas.drawPath(roads[i], p);
            }
        }
        if (detailed) online.draw(canvas, getWidth() / 2f, getHeight() / 2f, lat, lon, zoom, density, night, region);
        labels = 0;
        if (map != null) {
            for (int rank = 0; rank <= 3; rank++) {
                if ((rank >= 1 && zoom < .00015 * density) || (rank >= 2 && zoom < .0007 * density)
                        || (rank == 3 && zoom < .002 * density)) continue;
                for (LankaMap.Place town : towns) {
                    if (town.rank != rank) continue;
                    label(canvas, town.title, x(town.point.lon), y(town.point.lat), rank == 0 ? 13 : 11, rank <= 1);
                }
            }
            if (zoom > .002 * density) {
                Point corner = pointAt(0, 0), bottom = pointAt(getWidth(), getHeight());
                map.viewport(bottom.lat, corner.lon, corner.lat, bottom.lon, 5, edge -> {
                    if (labels >= 22) return;
                    String name = map.roadName(edge);
                    if (name.isEmpty()) return;
                    int i = map.shapeCount(edge) / 2;
                    label(canvas, name, x(map.lon(edge, i)), y(map.lat(edge, i)) - dp(5), 10, false);
                });
            }
        } else {
            label(canvas, "SRI LANKA", x(80760000), y(7830000), 14, true);
            label(canvas, "Colombo", x(79861200), y(6927000), 11, false);
            label(canvas, "Jaffna", x(80010500), y(9668500), 11, false);
        }
        if (route != null) {
            stroke(night ? 0xff182035 : 0xfff9fbff, 10); canvas.drawPath(routePath, p);
            stroke(night ? 0xff79a7ff : 0xff3967d3, 6); canvas.drawPath(routePath, p);
        }
        if (origin != null) dot(canvas, origin, 6, 0xff328b72);
        if (pin != null) {
            float x = x(pin.lon), y = y(pin.lat);
            path.rewind(); path.moveTo(x - dp(8), y - dp(11)); path.lineTo(x + dp(8), y - dp(11)); path.lineTo(x, y); path.close();
            fill(0xffad4873); canvas.drawPath(path, p); canvas.drawCircle(x, y - dp(13), dp(8), p);
            fill(Color.WHITE); canvas.drawCircle(x, y - dp(13), dp(2.5f), p);
        }
        if (gps != null) drawGps(canvas);
        scale(canvas);
    }

    private void rebuild() {
        dirty = false;
        coast.rewind(); routePath.rewind(); region.rewind();
        if (online.active()) {
            region.moveTo(x(clipRing[0].lon), y(clipRing[0].lat));
            for (int i = 1; i < clipRing.length; i++) region.lineTo(x(clipRing[i].lon), y(clipRing[i].lat));
            region.close();
            online.viewport(OpenFreeMapTile.visible(pointAt(0, 0), pointAt(getWidth(), getHeight()), zoom / density));
        }
        for (Path road : roads) road.rewind();
        for (Point[] ring : outline) {
            coast.moveTo(x(ring[0].lon), y(ring[0].lat));
            for (int i = 1; i < ring.length; i++) coast.lineTo(x(ring[i].lon), y(ring[i].lat));
            coast.close();
        }
        if (map != null) {
            Point nw = pointAt(-dp(8), -dp(8)), se = pointAt(getWidth() + dp(8), getHeight() + dp(8));
            int max = zoom > .0016 * density ? 6 : zoom > .00055 * density ? 5 : zoom > .0002 * density ? 4 : 2;
            map.viewport(se.lat, nw.lon, nw.lat, se.lon, max, edge -> {
                Path road = roads[map.category(edge)];
                float xx = x(map.lon(edge, 0)), yy = y(map.lat(edge, 0));
                road.moveTo(xx, yy);
                for (int i = 1, n = map.shapeCount(edge); i < n; i++) {
                    float px = x(map.lon(edge, i)), py = y(map.lat(edge, i));
                    if (i < n - 1 && Math.abs(px - xx) + Math.abs(py - yy) < .9f) continue;
                    road.lineTo(px, py); xx = px; yy = py;
                }
            });
        }
        if (route != null && route.size() > 0) {
            Point first = route.point(0);
            routePath.moveTo(x(first.lon), y(first.lat));
            for (int i = 1; i < route.size(); i++) { Point a = route.point(i); routePath.lineTo(x(a.lon), y(a.lat)); }
        }
    }

    private float roadWidth(int style) { return style <= 1 ? 2.8f : style <= 3 ? 2.15f : style == 4 ? 1.65f : 1.2f; }
    private void label(Canvas c, String text, float x, float y, float size, boolean strong) {
        if (labels == occupied.length || x < dp(12) || x > getWidth() - dp(46) || y < dp(16) || y > getHeight() - dp(32)) return;
        p.setTypeface(Typeface.create("sans-serif", strong ? Typeface.BOLD : Typeface.NORMAL));
        p.setTextSize(dp(size));
        float width = p.measureText(text);
        RectF b = occupied[labels];
        b.set(x - width / 2 - dp(4), y - dp(size + 3), x + width / 2 + dp(4), y + dp(4));
        if (b.left < dp(4) || b.right > getWidth() - dp(8)) return;
        for (int i = 0; i < labels; i++) if (RectF.intersects(b, occupied[i])) return;
        labels++;
        float left = x - width / 2;
        stroke(night ? 0xff202b2d : 0xfff7fcf6, 3.2f); c.drawText(text, left, y, p);
        fill(night ? 0xffd0dedb : 0xff334447); c.drawText(text, left, y, p);
    }
    private void dot(Canvas c, Point point, float radius, int color) {
        float x = x(point.lon), y = y(point.lat);
        fill(Color.WHITE); c.drawCircle(x, y, dp(radius + 2), p);
        fill(color); c.drawCircle(x, y, dp(radius), p);
    }
    private void drawGps(Canvas c) {
        float x = x(gps.lon), y = y(gps.lat);
        fill(0x303386c0); c.drawCircle(x, y, dp(17), p);
        if (bearing < 0) { dot(c, gps, 6, 0xff277eaa); return; }
        c.save(); c.rotate(bearing, x, y);
        path.rewind(); path.moveTo(x, y - dp(11)); path.lineTo(x + dp(7), y + dp(8));
        path.lineTo(x, y + dp(4)); path.lineTo(x - dp(7), y + dp(8)); path.close();
        stroke(Color.WHITE, 3); c.drawPath(path, p); fill(0xff277eaa); c.drawPath(path, p); c.restore();
    }
    private void scale(Canvas c) {
        double distance = LankaMapScale.barMeters(zoom, density);
        float l = dp(12), r = (float) (l + LankaMapScale.barPixels(distance, zoom)), bottom = getHeight() - dp(13);
        int ink = night ? 0xffd4e3e9 : 0xff354d59;
        fill(night ? 0xe025303a : 0xe8f4f7f4);
        c.drawRoundRect(l - dp(5), bottom - dp(18), Math.max(l + dp(25), r) + dp(5), bottom + dp(4), dp(4), dp(4), p);
        stroke(ink, 1.2f); c.drawLine(l, bottom, r, bottom, p);
        c.drawLine(l, bottom - dp(4), l, bottom, p); c.drawLine(r, bottom - dp(4), r, bottom, p);
        fill(ink); p.setTypeface(Typeface.MONOSPACE); p.setTextSize(dp(9));
        c.drawText(distance >= 1000 ? String.format(Locale.ROOT, "%.0f km", distance / 1000) : Math.round(distance) + " m", l, bottom - dp(5), p);
    }
    private void fill(int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); }
    private void stroke(int color, float width) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(width)); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(color);
    }
    private float dp(float f) { return f * density; }
}
