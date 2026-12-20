package com.wedio.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.List;

/**
 * Feed vertikal ala Shorts. Semua sentuhan diambil di sini: drag mengikuti jari, tap = play/pause,
 * tombol unduh dan bagikan dicek lewat koordinat.
 */
public class ShortsFeedView extends FrameLayout {

    private static final int SETTLE_MS = 320;

    private final List<ShortItem> items;
    private final float flingPxPerSec;
    private final PathInterpolator emphasized = new PathInterpolator(0.2f, 0f, 0f, 1f);

    // prev = index-1, cur = index, next = index+1 (di-rotasi saat ganti video)
    private ShortPage prev;
    private ShortPage cur;
    private ShortPage next;
    private int index = 0;

    private float downY;
    private float dragDy;
    private boolean dragging;
    private boolean animating;
    private ValueAnimator settleAnim;
    private VelocityTracker tracker;
    private final int touchSlop;

    public ShortsFeedView(Context context, List<ShortItem> items) {
        super(context);
        this.items = items;
        setBackgroundColor(Color.BLACK);

        ViewConfiguration vc = ViewConfiguration.get(context);
        touchSlop = vc.getScaledTouchSlop();
        flingPxPerSec = Ui.dp(context, 500);

        prev = new ShortPage(context);
        cur = new ShortPage(context);
        next = new ShortPage(context);
        addView(prev, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(next, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(cur, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Edge-to-edge: area system bar bawah dikosongkan dengan padding (latar hitam)
        setOnApplyWindowInsetsListener((v, insets) -> {
            int b = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.systemBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            setPadding(getPaddingLeft(), getPaddingTop(), getPaddingRight(), b);
            return insets;
        });
    }

    public void start() {
        if (items.isEmpty()) return;
        index = 0;
        bindRole(prev, -1);
        bindRole(cur, 0);
        bindRole(next, 1);
        cur.setActive(true);
        positionPages(0f);
    }

    public void setPlaying(boolean on) {
        if (cur != null) cur.setActive(on);
    }

    public void release() {
        prev.release();
        cur.release();
        next.release();
    }

    private void bindRole(ShortPage page, int i) {
        if (i < 0 || i >= items.size()) {
            page.clear();
        } else {
            page.bind(items.get(i));
        }
    }

    private void positionPages(float dy) {
        float h = getHeight();
        prev.setTranslationY(-h + dy);
        cur.setTranslationY(dy);
        next.setTranslationY(h + dy);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!dragging && !animating) positionPages(0f);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return true; // semua sentuhan datang ke onTouchEvent di sini
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (settleAnim != null && settleAnim.isRunning()) settleAnim.end();
                downY = ev.getY();
                dragDy = 0f;
                dragging = false;
                if (tracker == null) tracker = VelocityTracker.obtain();
                else tracker.clear();
                tracker.addMovement(ev);
                return true;

            case MotionEvent.ACTION_MOVE:
                if (tracker == null) return true;
                tracker.addMovement(ev);
                float rawDy = ev.getY() - downY;
                if (!dragging && Math.abs(rawDy) > touchSlop) dragging = true;
                if (dragging) {
                    dragDy = resist(rawDy);
                    positionPages(dragDy);
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (tracker == null) return true;
                tracker.addMovement(ev);
                tracker.computeCurrentVelocity(1000);
                if (dragging) {
                    settle(tracker.getYVelocity());
                } else if (action == MotionEvent.ACTION_UP) {
                    handleTap(ev);
                }
                dragging = false;
                return true;
        }
        return true;
    }

    /** Di ujung daftar, tarikan dilemahkan (efek karet). */
    private float resist(float dy) {
        boolean atStart = index <= 0 && dy > 0;
        boolean atEnd = index >= items.size() - 1 && dy < 0;
        return (atStart || atEnd) ? dy * 0.3f : dy;
    }

    private void settle(float vy) {
        float h = getHeight();
        boolean flingUp = vy < -flingPxPerSec;
        boolean flingDown = vy > flingPxPerSec;

        int dir = 0;
        if (dragDy < -h * 0.25f || (flingUp && dragDy < 0)) dir = 1;
        else if (dragDy > h * 0.25f || (flingDown && dragDy > 0)) dir = -1;

        if (dir == 1 && index >= items.size() - 1) dir = 0;
        if (dir == -1 && index <= 0) dir = 0;

        float target = dir == 1 ? -h : (dir == -1 ? h : 0f);
        animateTo(target, dir);
    }

    private void animateTo(float target, final int dir) {
        animating = true;
        settleAnim = ValueAnimator.ofFloat(dragDy, target);
        settleAnim.setDuration(SETTLE_MS);
        settleAnim.setInterpolator(emphasized);
        settleAnim.addUpdateListener(a -> {
            dragDy = (float) a.getAnimatedValue();
            positionPages(dragDy);
        });
        settleAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animating = false;
                if (dir != 0) {
                    commitSwitch(dir);
                } else {
                    dragDy = 0f;
                    positionPages(0f);
                }
            }
        });
        settleAnim.start();
    }

    private void commitSwitch(int dir) {
        if (dir == 1) {
            index++;
            ShortPage recycled = prev;
            prev = cur;
            cur = next;
            next = recycled;
            prev.setActive(false);
            cur.setActive(true);
            bindRole(next, index + 1);
        } else {
            index--;
            ShortPage recycled = next;
            next = cur;
            cur = prev;
            prev = recycled;
            next.setActive(false);
            cur.setActive(true);
            bindRole(prev, index - 1);
        }
        dragDy = 0f;
        positionPages(0f);
    }

    private void handleTap(MotionEvent ev) {
        switch (cur.hitTest(ev.getRawX(), ev.getRawY())) {
            case ShortPage.HIT_SHARE:
                shareCurrent();
                return;
            case ShortPage.HIT_DOWNLOAD:
                cur.askDownload();
                return;
            default:
                cur.togglePlayback();
        }
    }

    private void shareCurrent() {
        if (index < 0 || index >= items.size()) return;
        ShortItem item = items.get(index);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, item.title);
        send.putExtra(Intent.EXTRA_TEXT, item.title + "\n" + item.watchUrl());
        getContext().startActivity(Intent.createChooser(send, "Bagikan"));
    }
}
