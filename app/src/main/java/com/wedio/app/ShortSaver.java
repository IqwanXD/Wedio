package com.wedio.app;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Unduh Short ke Download/Wedio lewat MediaStore (Android 10+, tanpa izin penyimpanan).
 *  - Video  -> MP4 (video + audio progresif, apa adanya dari YouTube)
 *  - Audio  -> M4A (AAC asli dari YouTube, tanpa transcode)
 * Catatan: Android tidak punya encoder MP3 bawaan, jadi audio disimpan sebagai M4A.
 */
final class ShortSaver {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ShortSaver() { }

    static void save(Context c, final ShortItem item, final boolean video) {
        final Context app = c.getApplicationContext();
        toast(app, "Menyiapkan unduhan...");
        ShortsSource.POOL.execute(() -> {
            try {
                ShortsSource.Media m = ShortsSource.resolve(item.id);
                String url = video ? m.mp4Url : m.audioUrl;
                if (url == null) {
                    throw new IOException(video ? "video MP4 tidak tersedia untuk Short ini"
                                                : "audio tidak tersedia");
                }
                String ext = video ? ".mp4" : ".m4a";
                String mime = video ? "video/mp4" : "audio/mp4";
                String name = safeName(item.title) + "_" + item.id + ext;
                Uri dest = insertPending(app, name, mime);
                try {
                    copy(url, dest, app);
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    app.getContentResolver().update(dest, done, null, null);
                } catch (IOException e) {
                    app.getContentResolver().delete(dest, null, null);
                    throw e;
                }
                toast(app, "Tersimpan: Download/Wedio/" + name);
            } catch (Exception e) {
                toast(app, "Gagal mengunduh: " + e.getMessage());
            }
        });
    }

    private static Uri insertPending(Context app, String name, String mime) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Wedio");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("gagal membuat berkas di penyimpanan");
        return uri;
    }

    private static void copy(String url, Uri dest, Context app) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", NewPipeDownloader.UA);
        try (InputStream in = conn.getInputStream();
             OutputStream out = app.getContentResolver().openOutputStream(dest)) {
            if (out == null) throw new IOException("tidak bisa menulis berkas");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            conn.disconnect();
        }
    }

    static String safeName(String title) {
        String s = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\n\\r]", "_").trim();
        if (s.isEmpty()) s = "short";
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    static void toast(final Context c, final String msg) {
        MAIN.post(() -> Toast.makeText(c, msg, Toast.LENGTH_SHORT).show());
    }
}
