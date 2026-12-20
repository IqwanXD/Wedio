package com.wedio.app;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * HTTP untuk NewPipeExtractor. Memakai HttpURLConnection, tanpa OkHttp dan tanpa AndroidX.
 * Menyimpan cookie YouTube (Set-Cookie) selama proses hidup dan mengirimkannya lagi. Tanpa cookie,
 * YouTube bisa menyajikan halaman persetujuan (consent) alih-alih halaman video/hasil, dan
 * ekstraktor gagal mengurainya.
 */
final class NewPipeDownloader extends Downloader {

    /**
     * User-Agent desktop Firefox ESR, sama dengan yang dipakai test resmi NewPipeExtractor.
     * Penting: YouTube memberi halaman web versi ponsel bila UA-nya Chrome Android, dan ekstraktor
     * mengurai halaman versi desktop (versi klien, base.js, parameter n). Klien seperti visionOS
     * mengirim UA-nya sendiri lewat header request, yang menimpa nilai ini.
     */
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0";

    /** Cookie YouTube. SOCS=CAI menandai persetujuan cookie sudah diberikan. */
    private static final Map<String, String> COOKIES = new ConcurrentHashMap<>();

    static {
        COOKIES.put("SOCS", "CAI");
    }

    @Override
    public Response execute(Request request) throws IOException, ReCaptchaException {
        boolean yt = isYouTube(request.url());
        HttpURLConnection c = (HttpURLConnection) new URL(request.url()).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestMethod(request.httpMethod());
        c.setRequestProperty("User-Agent", UA);

        Map<String, List<String>> headers = request.headers();
        if (headers != null) {
            for (Map.Entry<String, List<String>> h : headers.entrySet()) {
                if (h.getKey() == null || h.getValue() == null) continue;
                // Accept-Encoding dibiarkan ke HttpURLConnection agar gzip diurus sendiri
                if ("Accept-Encoding".equalsIgnoreCase(h.getKey())) continue;
                boolean first = true;
                for (String v : h.getValue()) {
                    if (first) c.setRequestProperty(h.getKey(), v);
                    else c.addRequestProperty(h.getKey(), v);
                    first = false;
                }
            }
        }

        if (yt && !COOKIES.isEmpty()) {
            String jar = cookieHeader();
            String existing = c.getRequestProperty("Cookie");
            c.setRequestProperty("Cookie", existing == null || existing.isEmpty() ? jar : existing + "; " + jar);
        }

        byte[] data = request.dataToSend();
        if (data != null) {
            c.setDoOutput(true);
            OutputStream o = c.getOutputStream();
            try {
                o.write(data);
            } finally {
                o.close();
            }
        }

        try {
            int code = c.getResponseCode();
            if (code == 429) throw new ReCaptchaException("reCaptcha Challenge requested", request.url());

            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = in == null ? "" : new String(readAll(in), "UTF-8");

            Map<String, List<String>> rh = new HashMap<>();
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                if (e.getKey() == null) continue;
                rh.put(e.getKey(), e.getValue());
                if (yt && "Set-Cookie".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                    for (String sc : e.getValue()) storeCookie(sc);
                }
            }
            String msg = c.getResponseMessage();
            return new Response(code, msg == null ? "" : msg, rh, body, c.getURL().toString());
        } finally {
            c.disconnect();
        }
    }

    private static boolean isYouTube(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.ROOT);
        return u.contains("youtube.com") || u.contains("youtubei.googleapis.com");
    }

    private static String cookieHeader() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : COOKIES.entrySet()) {
            if (b.length() > 0) b.append("; ");
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    /** Ambil pasangan nama=nilai dari satu header Set-Cookie. Nilai kosong berarti cookie dihapus. */
    private static void storeCookie(String setCookie) {
        if (setCookie == null) return;
        int semi = setCookie.indexOf(';');
        String pair = semi < 0 ? setCookie : setCookie.substring(0, semi);
        int eq = pair.indexOf('=');
        if (eq <= 0) return;
        String name = pair.substring(0, eq).trim();
        String value = pair.substring(eq + 1).trim();
        if (name.isEmpty()) return;
        if (value.isEmpty()) COOKIES.remove(name);
        else COOKIES.put(name, value);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream is = in) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}
