import java.io.File;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import lk.vezel.console.nav.LankaCompiler;
import lk.vezel.console.nav.LankaMap;
import lk.vezel.console.nav.LankaRegion.Point;
import lk.vezel.console.nav.LankaRouter;

/** Compile with nav/*.java, then run NavigationDemo katubedda.osm.pbf <scratch-dir> > shared/navigation/katubedda-demo.json. */
public final class NavigationDemo {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Specify the Katubedda PBF and an empty scratch directory.");
        File scratch = new File(args[1]);
        if (!scratch.isDirectory() && !scratch.mkdirs()) throw new IllegalArgumentException("Cannot create scratch directory.");
        File pack = new File(scratch, "katubedda.vlk");
        LankaCompiler.compile(new File(args[0]), scratch, pack, (s, done, total) -> {});
        LankaMap map = LankaMap.open(pack);
        Point start = Point.of(6.800558, 79.888439);
        String[] titles = {"Thelawala Road", "Katubedda–Piliyandala Road", "Don Pedrick Road"};
        Point[] ends = {Point.of(6.806319, 79.896292), Point.of(6.794825, 79.901120), Point.of(6.798364, 79.896569)};
        // Fail before writing the sample if any route is missing from the input.
        LankaRouter.Route[] routes = new LankaRouter.Route[ends.length];
        for (int i = 0; i < ends.length; i++) routes[i] = LankaRouter.route(map, start, ends[i]);
        PrintWriter out = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
        out.print("{\"area\":\"Katubedda, Moratuwa\",\"roads\":[\n");
        for (int e = 0; e < map.edgeCount(); e++) {
            if (e > 0) out.print(",\n");
            out.print("[" + map.category(e) + "," + quote(map.roadName(e)) + ",[");
            for (int j = 0; j < map.shapeCount(e); j++) {
                if (j > 0) out.print(',');
                out.print(point(map.lat(e, j), map.lon(e, j)));
            }
            out.print("]]");
        }
        out.print("\n],\"routes\":[\n");
        for (int i = 0; i < routes.length; i++) {
            if (i > 0) out.print(",\n");
            LankaRouter.Route route = routes[i];
            out.print("{\"name\":" + quote(titles[i]) + ",\"meters\":" + Math.round(route.meters) + ",\"seconds\":" + Math.round(route.seconds) + ",\"path\":[");
            for (int j = 0; j < route.size(); j++) {
                if (j > 0) out.print(',');
                out.print(point(route.point(j).lat, route.point(j).lon));
            }
            out.print("],\"steps\":[");
            for (int j = 0; j < route.steps.size(); j++) {
                if (j > 0) out.print(',');
                LankaRouter.Step s = route.steps.get(j);
                out.print("[" + Math.round(s.at) + "," + quote(s.icon) + "," + quote(s.instruction) + "]");
            }
            out.print("]}");
        }
        out.println("\n]}"); out.flush();
    }

    private static String point(int lat, int lon) { return "[" + lat + "," + lon + "]"; }
    private static String quote(String text) {
        StringBuilder escaped = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"' || ch == '\\') escaped.append('\\');
            if (ch < 32) escaped.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
            else escaped.append(ch);
        }
        return escaped.append('"').toString();
    }
}
