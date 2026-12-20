package com.wedio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class Ui {

    private static final int[] AVATAR_COLORS = {
            0xFF6750A4, 0xFF7D5260, 0xFF386A20,
            0xFF8C4A60, 0xFF006A6A, 0xFF5B5D72
    };

    private Ui() {}

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static int avatarColor(String key) {
        int i = key == null ? 0 : Math.abs(key.hashCode()) % AVATAR_COLORS.length;
        return AVATAR_COLORS[i];
    }

    /** Muat gambar profil di background thread, lalu tampilkan jika masih relevan. */
    static void loadAvatar(final String url, final ImageView target) {
        target.setTag(url);
        if (url == null || url.isEmpty()) return;

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                try (InputStream in = conn.getInputStream()) {
                    final Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp == null) return;
                    target.post(() -> {
                        if (url.equals(target.getTag())) {
                            target.setImageBitmap(bmp);
                            target.setVisibility(View.VISIBLE);
                        }
                    });
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}
