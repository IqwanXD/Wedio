package com.wedio.app;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Satu halaman Short full-screen: video, info, progress, tombol unduh dan bagikan. */
final class ShortPage extends FrameLayout implements TextureView.SurfaceTextureListener {

    static final int HIT_NONE = 0;
    static final int HIT_SHARE = 1;
    static final int HIT_DOWNLOAD = 2;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long TICK_MS = 200;

    private final TextureView texture;
    private final ImageView thumb;
    private final ImageView playBadge;
    private final TextView statusView;
    private final TextView authorView;
    private final TextView titleView;
    private final ProgressBar progress;
    private final LinearLayout infoBlock;
    private final LinearLayout actionColumn;
    private final FrameLayout downloadButton;
    private final FrameLayout shareButton;

    private ShortItem item;
    private ShortsSource.Media media;
    private MediaPlayer player;
    private Surface surface;
    private long token;
    private boolean prepared;
    private boolean active;
    private boolean userPaused;
    private boolean attached;
    private int videoW;
    private int videoH;

    private Runnable hideBadge;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (attached) MAIN.postDelayed(this, TICK_MS);
        }
    };

    ShortPage(Context ctx) {
        super(ctx);
        setBackgroundColor(Color.BLACK);

        texture = new TextureView(ctx);
        texture.setSurfaceTextureListener(this);
        addView(texture, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        thumb = new ImageView(ctx);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(thumb, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        // Gradasi tipis di bawah agar teks terbaca tanpa kotak latar
        View scrim = new View(ctx);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xCC000000, 0x00000000});
        scrim.setBackground(g);
        addView(scrim, new LayoutParams(MATCH_PARENT, dp(ctx, 280), Gravity.BOTTOM));

        // Status (memuat / gagal)
        statusView = text(ctx, 14, false);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(ctx, 24), 0, dp(ctx, 24), 0);
        addView(statusView, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));

        // Ikon play/pause sementara
        int badgeSize = dp(ctx, 84);
        playBadge = new ImageView(ctx);
        playBadge.setImageResource(R.drawable.ic_play);
        playBadge.setBackground(circle(0x66000000));
        int pad = dp(ctx, 22);
        playBadge.setPadding(pad, pad, pad, pad);
        playBadge.setAlpha(0f);
        addView(playBadge, new LayoutParams(badgeSize, badgeSize, Gravity.CENTER));
        hideBadge = () -> playBadge.animate().alpha(0f).setDuration(200).start();

        // Info kiri-bawah: @author · durasi, lalu judul
        infoBlock = new LinearLayout(ctx);
        infoBlock.setOrientation(LinearLayout.VERTICAL);
        infoBlock.setPadding(dp(ctx, 16), 0, dp(ctx, 92), 0);
        authorView = text(ctx, 16, true);
        authorView.setMaxLines(1);
        authorView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        infoBlock.addView(authorView, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        titleView = text(ctx, 15, false);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        titleLp.topMargin = dp(ctx, 8);
        infoBlock.addView(titleView, titleLp);
        addView(infoBlock, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));

        // Kolom tombol kanan-bawah: unduh di atas, bagikan di bawah
        actionColumn = new LinearLayout(ctx);
        actionColumn.setOrientation(LinearLayout.VERTICAL);
        actionColumn.setGravity(Gravity.CENTER_HORIZONTAL);
        downloadButton = actionButton(ctx, R.drawable.ic_download);
        shareButton = actionButton(ctx, R.drawable.ic_share);
        LinearLayout.LayoutParams shareLp = new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52));
        shareLp.topMargin = dp(ctx, 14);
        actionColumn.addView(downloadButton, new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52)));
        actionColumn.addView(shareButton, shareLp);
        addView(actionColumn, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.END));

        // Progress tipis di tepi bawah
        progress = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgress(0);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
        addView(progress, new LayoutParams(MATCH_PARENT, dp(ctx, 3), Gravity.BOTTOM));

        setBottomInset(0);
    }

    private static FrameLayout actionButton(Context ctx, int iconRes) {
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(circle(0x66000000));
        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        int p = dp(ctx, 13);
        icon.setPadding(p, p, p, p);
        box.addView(icon, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        return box;
    }

    private static TextView text(Context ctx, float sp, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(android.graphics.Typeface.create(bold ? "sans-serif-medium" : "sans-serif",
                android.graphics.Typeface.NORMAL));
        tv.setShadowLayer(dp(ctx, 3), 0, dp(ctx, 1), 0xCC000000);
        return tv;
    }

    private static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private static int dp(Context c, float v) {
        return Ui.dp(c, v);
    }

    // ------------------------------------------------------------ data

    void bind(ShortItem it) {
        token++;
        releasePlayer();
        item = it;
        media = null;
        prepared = false;
        active = false;
        userPaused = false;
        videoW = 0;
        videoH = 0;

        authorView.setText("@" + it.author + "  \u00B7  " + ShortsSource.formatDuration(it.durationSec));
        titleView.setText(it.title);
        thumb.setImageDrawable(null);
        thumb.setAlpha(1f);
        thumb.setVisibility(VISIBLE);
        Ui.loadAvatar(it.thumbUrl, thumb);
        texture.setTransform(null);
        playBadge.setAlpha(0f);
        setVisibility(VISIBLE);
        load();
    }

    void clear() {
        token++;
        item = null;
        media = null;
        releasePlayer();
        setVisibility(INVISIBLE);
    }

    /** Ambil URL stream di latar belakang, lalu buka pemutar di main thread. */
    private void load() {
        final ShortItem it = item;
        if (it == null) return;
        if (media != null) {
            openPlayer();
            return;
        }
        setStatus("Memuat video...");
        final long my = token;
        ShortsSource.POOL.execute(() -> {
            try {
                final ShortsSource.Media m = ShortsSource.resolve(it.id, true);
                MAIN.post(() -> {
                    if (my != token) return;
                    media = m;
                    openPlayer();
                });
            } catch (Exception e) {
                android.util.Log.e("ShortPage", "Gagal resolve Short " + it.id, e);
                MAIN.post(() -> {
                    if (my == token) setStatus("Gagal memuat. Ketuk untuk coba lagi");
                });
            }
        });
    }

    private void openPlayer() {
        if (media == null) return;
        String url = media.mp4Url != null ? media.mp4Url : media.audioUrl;
        if (url == null) {
            setStatus("Video tidak bisa diputar. Ketuk untuk coba lagi");
            return;
        }
        releasePlayer();
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build());
        mp.setLooping(true);
        mp.setOnVideoSizeChangedListener((p, w, h) -> {
            if (p != player) return;
            videoW = w;
            videoH = h;
            applyCrop();
        });
        mp.setOnPreparedListener(p -> {
            if (p != player) return;
            prepared = true;
            setStatus(null);
            thumb.animate().alpha(0f).setDuration(250).start();
            if (active && !userPaused) p.start();
        });
        mp.setOnErrorListener((p, what, extra) -> {
            if (p == player) {
                android.util.Log.w("ShortPage", "MediaPlayer gagal what=" + what + " extra=" + extra);
                media = null;                    // URL bisa kedaluwarsa: ambil ulang saat dicoba lagi
                if (item != null) ShortsSource.evict(item.id);
                releasePlayer();
                setStatus("Video gagal diputar. Ketuk untuk coba lagi");
            }
            return true;
        });
        if (surface != null) mp.setSurface(surface);
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", NewPipeDownloader.UA);
            headers.put("Referer", "https://www.youtube.com/");
            headers.put("Origin", "https://www.youtube.com");
            headers.put("Accept", "*/*");
            mp.setDataSource(getContext(), Uri.parse(url), headers);
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            media = null;
            releasePlayer();
            setStatus("Video gagal diputar. Ketuk untuk coba lagi");
        }
    }

    private void releasePlayer() {
        MediaPlayer mp = player;
        player = null;
        prepared = false;
        if (mp != null) {
            try {
                mp.release();
            } catch (RuntimeException ignored) {
            }
        }
    }

    // ------------------------------------------------------------ playback

    void setActive(boolean on) {
        active = on;
        if (player == null || !prepared) return;
        if (!on) {
            if (player.isPlaying()) player.pause();
        } else if (!userPaused && !player.isPlaying()) {
            player.start();
        }
    }

    void togglePlayback() {
        if (!prepared || player == null) {
            if (media == null && item != null) load();   // gagal sebelumnya: coba lagi
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            userPaused = true;
            showBadge(R.drawable.ic_pause);
        } else {
            player.start();
            userPaused = false;
            showBadge(R.drawable.ic_play);
        }
    }

    private void showBadge(int res) {
        playBadge.removeCallbacks(hideBadge);
        playBadge.animate().cancel();
        playBadge.setImageResource(res);
        playBadge.setAlpha(1f);
        playBadge.setScaleX(0.8f);
        playBadge.setScaleY(0.8f);
        playBadge.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
        playBadge.postDelayed(hideBadge, 450);
    }

    private void updateProgress() {
        if (player == null || !prepared) return;
        try {
            int dur = player.getDuration();
            if (dur > 0) progress.setProgress((int) (player.getCurrentPosition() * 1000L / dur));
        } catch (IllegalStateException ignored) {
        }
    }

    private void setStatus(String msg) {
        statusView.setText(msg == null ? "" : msg);
        statusView.setVisibility(msg == null ? GONE : VISIBLE);
    }

    // ------------------------------------------------------------ tombol

    /** Tombol mana yang tersentuh pada koordinat layar. */
    int hitTest(float rawX, float rawY) {
        if (inside(shareButton, rawX, rawY)) return HIT_SHARE;
        if (inside(downloadButton, rawX, rawY)) return HIT_DOWNLOAD;
        return HIT_NONE;
    }

    private static boolean inside(View v, float rawX, float rawY) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int pad = Ui.dp(v.getContext(), 12);
        return rawX >= loc[0] - pad && rawX <= loc[0] + v.getWidth() + pad
                && rawY >= loc[1] - pad && rawY <= loc[1] + v.getHeight() + pad;
    }

    /** Pilihan unduhan: MP4 video atau audio M4A. */
    void askDownload() {
        final ShortItem it = item;
        if (it == null) return;
        new AlertDialog.Builder(getContext())
                .setTitle(it.title)
                .setItems(new String[]{"Video (MP4)", "Audio (M4A)"}, (d, which) ->
                        ShortSaver.save(getContext(), it, which == 0))
                .show();
    }

    ShortItem currentItem() {
        return item;
    }

    void setBottomInset(int px) {
        int gap = dp(getContext(), 28);
        FrameLayout.LayoutParams il = (FrameLayout.LayoutParams) infoBlock.getLayoutParams();
        il.bottomMargin = px + gap;
        infoBlock.setLayoutParams(il);
        FrameLayout.LayoutParams al = (FrameLayout.LayoutParams) actionColumn.getLayoutParams();
        al.bottomMargin = px + gap;
        al.rightMargin = dp(getContext(), 16);
        actionColumn.setLayoutParams(al);
    }

    // ------------------------------------------------------------ surface & crop

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        surface = new Surface(st);
        if (player != null) player.setSurface(surface);
        applyCrop();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        applyCrop();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (player != null) {
            try {
                player.setSurface(null);
            } catch (RuntimeException ignored) {
            }
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }

    /** Center-crop: video mengisi layar tanpa distorsi. */
    private void applyCrop() {
        int tw = texture.getWidth();
        int th = texture.getHeight();
        if (videoW <= 0 || videoH <= 0 || tw <= 0 || th <= 0) return;
        float scale = Math.max((float) tw / videoW, (float) th / videoH);
        Matrix m = new Matrix();
        m.setScale(videoW * scale / tw, videoH * scale / th, tw / 2f, th / 2f);
        texture.setTransform(m);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        applyCrop();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        MAIN.post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        MAIN.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    void release() {
        token++;
        MAIN.removeCallbacks(tick);
        releasePlayer();
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }
}
