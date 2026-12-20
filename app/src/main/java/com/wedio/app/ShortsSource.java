package com.wedio.app;

import android.util.Log;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sumber YouTube Shorts lewat NewPipeExtractor (library yang sama dengan aplikasi NewPipe).
 *  - fetchRandom: mencari beberapa kata kunci paralel, lalu menyaring hasil berdurasi <= 60 detik.
 *  - resolve: mengambil URL MP4 (video+audio, progresif) dan URL audio M4A untuk satu video.
 * Tanpa login, tanpa API key.
 */
final class ShortsSource {

    private static final String TAG = "ShortsSource";
    private static final int MAX_SHORT_SEC = 60;
    private static final long RESOLVE_TTL_MS = 20 * 60 * 1000L;

    private static final String[] QUERIES = {
            "shorts", "#shorts", "shorts viral", "shorts funny", "shorts music",
            "shorts tips", "shorts dance", "shorts cooking", "shorts gaming", "shorts animals",
            "shorts travel", "shorts sport"
    };

    private static final Pattern ID_PATTERN =
            Pattern.compile("(?:v=|/shorts/|youtu\\.be/|/embed/)([A-Za-z0-9_-]{11})");

    static final ExecutorService POOL = Executors.newFixedThreadPool(4);

    private static boolean inited;
    private static final Map<String, Media> RESOLVED = new HashMap<>();

    private ShortsSource() { }

    /** Hasil resolve: URL yang bisa diputar atau diunduh. Null bila format tidak tersedia. */
    static final class Media {
        final String mp4Url;     // video + audio, MP4 progresif
        final String audioUrl;   // audio M4A (AAC) asli, tanpa transcode
        final long createdMs = System.currentTimeMillis();

        Media(String mp4Url, String audioUrl) {
            this.mp4Url = mp4Url;
            this.audioUrl = audioUrl;
        }
    }

    static synchronized void init() {
        if (!inited) {
            NewPipe.init(new NewPipeDownloader());
            inited = true;
        }
    }

    /** Ambil hingga {@code count} Shorts acak dari beberapa kata kunci. Panggil di luar main thread. */
    static List<ShortItem> fetchRandom(int count) throws Exception {
        init();
        List<String> qs = new ArrayList<>(Arrays.asList(QUERIES));
        Collections.shuffle(qs);
        List<String> pick = qs.subList(0, Math.min(4, qs.size()));

        ExecutorService pool = Executors.newFixedThreadPool(pick.size());
        List<Callable<List<ShortItem>>> tasks = new ArrayList<>();
        for (final String q : pick) tasks.add(() -> search(q));
        List<Future<List<ShortItem>>> futures = pool.invokeAll(tasks, 20, TimeUnit.SECONDS);
        pool.shutdownNow();

        Map<String, ShortItem> unique = new LinkedHashMap<>();
        for (Future<List<ShortItem>> f : futures) {
            if (f.isCancelled()) continue;
            try {
                for (ShortItem it : f.get()) unique.putIfAbsent(it.id, it);
            } catch (Exception e) {
                Log.w(TAG, "Pencarian gagal: " + e);
            }
        }
        List<ShortItem> out = new ArrayList<>(unique.values());
        Collections.shuffle(out);
        return out.subList(0, Math.min(count, out.size()));
    }

    static List<ShortItem> search(String q) throws Exception {
        init();
        SearchInfo info = SearchInfo.getInfo(ServiceList.YouTube,
                ServiceList.YouTube.getSearchQHFactory().fromQuery(q, Collections.<String>emptyList(), ""));
        List<ShortItem> out = new ArrayList<>();
        for (InfoItem it : info.getRelatedItems()) {
            if (!(it instanceof StreamInfoItem)) continue;
            StreamInfoItem s = (StreamInfoItem) it;
            long dur = s.getDuration();
            if (dur <= 0 || dur > MAX_SHORT_SEC) continue;     // siaran langsung & video panjang dilewati
            String id = videoId(s.getUrl());
            if (id.isEmpty()) continue;
            String artist = s.getUploaderName() == null ? "" : s.getUploaderName();
            if (artist.endsWith(" - Topic")) artist = artist.substring(0, artist.length() - 8);
            out.add(new ShortItem(id, s.getName(), artist, dur, bestThumb(s.getThumbnails())));
        }
        return out;
    }

    /** Ambil URL stream untuk satu video. Hasil disimpan sebentar agar tidak diambil ulang. */
    static Media resolve(String id) throws Exception {
        return resolve(id, false);
    }

    /** Resolve ulang dan buang URL lama; dipakai saat pemutar melaporkan URL gagal. */
    static Media resolve(String id, boolean refresh) throws Exception {
        init();
        synchronized (RESOLVED) {
            if (refresh) {
                RESOLVED.remove(id);
            } else {
                Media cached = RESOLVED.get(id);
                if (cached != null && System.currentTimeMillis() - cached.createdMs < RESOLVE_TTL_MS) return cached;
            }
        }
        StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube,
                "https://www.youtube.com/watch?v=" + id);

        String mp4 = null;
        int bestH = -1;
        for (VideoStream v : info.getVideoStreams()) {
            if (v.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
            if (v.getFormat() != MediaFormat.MPEG_4) continue;      // hanya MP4 yang bisa disimpan sebagai .mp4
            String u = v.getContent();
            if (u == null || u.isEmpty()) continue;
            if (v.getHeight() > bestH) {
                bestH = v.getHeight();
                mp4 = u;
            }
        }

        String audio = null;
        boolean audioM4a = false;
        int bestBr = -1;
        for (AudioStream a : info.getAudioStreams()) {
            if (a.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
            AudioTrackType tt = a.getAudioTrackType();
            if (tt != null && tt != AudioTrackType.ORIGINAL) continue;
            String u = a.getContent();
            if (u == null || u.isEmpty()) continue;
            boolean m4a = a.getFormat() == MediaFormat.M4A;
            int br = a.getAverageBitrate();
            if ((m4a && !audioM4a) || (m4a == audioM4a && br > bestBr)) {
                audio = u;
                bestBr = br;
                audioM4a = m4a;
            }
        }

        if (mp4 == null && audio == null) throw new IOException("Tidak ada stream yang bisa dipakai");
        Media m = new Media(mp4, audio);
        synchronized (RESOLVED) {
            RESOLVED.put(id, m);
        }
        return m;
    }

    static void evict(String id) {
        synchronized (RESOLVED) {
            RESOLVED.remove(id);
        }
    }

    /** Ambil videoId dari URL /shorts/ID, watch?v=ID, atau youtu.be/ID. Kosong bila tidak ketemu. */
    static String videoId(String url) {
        if (url == null) return "";
        Matcher m = ID_PATTERN.matcher(url);
        return m.find() ? m.group(1) : "";
    }

    private static String bestThumb(List<Image> thumbs) {
        if (thumbs == null) return "";
        String best = "";
        int bestH = -2;
        for (Image im : thumbs) {
            if (im.getHeight() > bestH) {
                bestH = im.getHeight();
                best = im.getUrl();
            }
        }
        return best == null ? "" : best;
    }

    static String formatDuration(long sec) {
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }
}
