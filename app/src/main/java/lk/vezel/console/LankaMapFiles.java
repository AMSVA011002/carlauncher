package lk.vezel.console;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;

import lk.vezel.console.nav.LankaCompiler;
import lk.vezel.console.nav.LankaMap;

/** The only navigation network request is the explicit download of this country extract. */
final class LankaMapFiles {
    static final String SOURCE = "https://download.geofabrik.de/asia/sri-lanka-latest.osm.pbf";
    private static final long MAX_BYTES = 280L * 1024 * 1024;
    private static final long FREE_BYTES = 580L * 1024 * 1024;
    private final Context context;
    private final File directory, current;

    LankaMapFiles(Context context) {
        this.context = context.getApplicationContext();
        directory = new File(context.getFilesDir(), "offline-lk");
        current = new File(directory, "sri-lanka.vlk");
    }

    boolean installed() { return current.isFile(); }
    long bytes() { return current.length(); }
    LankaMap open() throws IOException { return installed() ? LankaMap.open(current) : null; }
    void remove() throws IOException {
        if (installed() && !current.delete()) throw new IOException("Could not remove the saved map.");
    }

    LankaMap install(Uri local, LankaCompiler.Progress progress) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Map storage is not available.");
        if (new StatFs(directory.getPath()).getAvailableBytes() < FREE_BYTES) {
            throw new IOException("Free at least 580 MB on the head unit to download and prepare the Sri Lanka map.");
        }
        // Clear interrupted staging from a process death. A single serialized worker calls install().
        File staging = new File(directory, "staging");
        clear(staging);
        if (!staging.mkdir()) throw new IOException("Map storage is not available.");
        try {
            File extract = new File(staging, "sri-lanka.osm.pbf"), built = new File(staging, "sri-lanka.new");
            if (local == null) download(extract, progress);
            else try (InputStream in = context.getContentResolver().openInputStream(local)) {
                if (in == null) throw new IOException("The selected map file could not be read.");
                copy(in, -1, extract, "Importing the Sri Lanka extract", progress);
            }
            LankaCompiler.compile(extract, staging, built, progress);
            progress.set("Opening the offline map", 0, 0);
            LankaMap checked = LankaMap.open(built);
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            // Same filesystem: keep any previous pack intact until a complete, readable replacement exists.
            if (!built.renameTo(current)) throw new IOException("Could not save the Sri Lanka map.");
            return checked;
        } finally { clear(staging); }
    }

    private static void download(File target, LankaCompiler.Progress progress) throws IOException {
        URL url = new URL(SOURCE);
        for (int redirect = 0; redirect < 4; redirect++) {
            if (!"https".equals(url.getProtocol()) || !"download.geofabrik.de".equals(url.getHost())
                    || url.getUserInfo() != null || url.getQuery() != null || (url.getPort() != -1 && url.getPort() != 443)
                    || !url.getPath().matches("/asia/(sri-lanka/)?sri-lanka-(latest|[0-9]{6})\\.osm\\.pbf")) {
                throw new IOException("Unexpected redirect for the Sri Lanka map. Try importing its PBF file instead.");
            }
            HttpURLConnection request = (HttpURLConnection) url.openConnection();
            request.setInstanceFollowRedirects(false);
            request.setConnectTimeout(15_000); request.setReadTimeout(15_000);
            request.setRequestProperty("Accept-Encoding", "identity");
            request.setRequestProperty("User-Agent", "VezelDriveConsole/1.7 (Sri Lanka offline map)");
            try {
                int response = request.getResponseCode();
                if (response == 200) {
                    try (InputStream in = request.getInputStream()) {
                        copy(in, request.getContentLength(), target, "Downloading Sri Lanka only", progress);
                    }
                    return;
                }
                String location = request.getHeaderField("Location");
                if (response >= 300 && response < 400 && location != null) url = new URL(url, location);
                else throw new IOException("Map download unavailable (HTTP " + response + "). Try Wi-Fi or import the Sri Lanka PBF.");
            } finally { request.disconnect(); }
        }
        throw new IOException("Too many redirects for the Sri Lanka map. Try importing its PBF file instead.");
    }

    private static void copy(InputStream in, long total, File target, String stage, LankaCompiler.Progress progress) throws IOException {
        if (total > MAX_BYTES) throw new IOException("That file is too large to be the Sri Lanka map.");
        try (FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            long received = 0;
            progress.set(stage, 0, total);
            for (int n; (n = in.read(buffer)) != -1;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                received += n;
                if (received > MAX_BYTES) throw new IOException("That file is too large to be the Sri Lanka map.");
                out.write(buffer, 0, n);
                progress.set(stage, received, total);
            }
            if (received == 0 || (total >= 0 && total != received)) throw new IOException("The map file was incomplete. Try again.");
        }
    }

    private static void clear(File entry) {
        File[] children = entry.listFiles();
        if (children != null) for (File child : children) clear(child);
        entry.delete();
    }
}
