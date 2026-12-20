package com.wedio.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String TAG = "MainActivity";

    private ShortsFeedView feed;
    private FrameLayout root;
    private ProgressBar progress;
    private TextView statusText;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        enableEdgeToEdge();

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        statusText = new TextView(this);
        statusText.setTextColor(Color.WHITE);
        statusText.setGravity(Gravity.CENTER);
        statusText.setTextSize(15);
        statusText.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
        root.addView(statusText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        loadFeedAsync();
    }

    private void showLoading() {
        progress.setVisibility(View.VISIBLE);
        statusText.setText("Mengambil YouTube Shorts...");
        statusText.setVisibility(View.VISIBLE);
        statusText.setOnClickListener(null);
    }

    private void loadFeedAsync() {
        showLoading();
        executor.execute(() -> {
            List<ShortItem> items = null;
            String errorMsg = null;
            try {
                items = ShortsSource.fetchRandom(10);
            } catch (Exception e) {
                Log.e(TAG, "Gagal memuat Shorts", e);
                errorMsg = e.getMessage();
            }

            final List<ShortItem> finalItems = items;
            final String finalError = errorMsg;
            mainHandler.post(() -> {
                progress.setVisibility(View.GONE);
                if (finalItems == null || finalItems.isEmpty()) {
                    statusText.setText("Gagal memuat Shorts.\n"
                            + (finalError != null ? finalError : "Ketuk untuk coba lagi"));
                    statusText.setOnClickListener(v -> loadFeedAsync());
                    return;
                }
                statusText.setVisibility(View.GONE);
                feed = new ShortsFeedView(MainActivity.this, finalItems);
                root.addView(feed, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                feed.start();
                feed.requestApplyInsets();
            });
        });
    }

    private void enableEdgeToEdge() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.BLACK);

        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        w.setNavigationBarContrastEnforced(false);
        w.setStatusBarContrastEnforced(false);
        w.setDecorFitsSystemWindows(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (feed != null) feed.setPlaying(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (feed != null) feed.setPlaying(false);
    }

    @Override
    protected void onDestroy() {
        if (feed != null) feed.release();
        executor.shutdownNow();
        super.onDestroy();
    }
}
