package com.drivecockpit.ui;

import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/**
 * Smooth hardware-accelerated horizontal car launcher pager with finger-swipe
 * snapping between Home, App Drawer, and optional Pro Drive pages.
 */
public class CarWorkspacePager extends HorizontalScrollView {
    public interface PageListener {
        void onPageChanged(int page);
    }

    private final LinearLayout track;
    private PageListener pageListener;
    private int currentPage = 0;
    private float downX;
    private final GestureDetector flingDetector;

    public CarWorkspacePager(Context context) {
        super(context);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
        setFocusable(false);
        setFocusableInTouchMode(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            setDefaultFocusHighlightEnabled(false);
        }

        track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        super.addView(track, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        flingDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                int pageW = getWidth();
                if (pageW <= 0) return false;
                if (Math.abs(vx) > 450f) {
                    int next = vx < 0 ? Math.min(getPageCount() - 1, currentPage + 1)
                            : Math.max(0, currentPage - 1);
                    goToPage(next, true);
                    return true;
                }
                return false;
            }
        });
    }

    public void setPageListener(PageListener l) {
        this.pageListener = l;
    }

    public int getPageCount() {
        int visible = 0;
        for (int i = 0; i < track.getChildCount(); i++) {
            if (track.getChildAt(i).getVisibility() != View.GONE) visible++;
        }
        return visible;
    }

    public int getCurrentPage() {
        return currentPage;
    }

    public void clearPages() {
        track.removeAllViews();
        currentPage = 0;
        scrollTo(0, 0);
    }

    public void addPage(View page) {
        int w = getWidth();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                w > 0 ? w : getResources().getDisplayMetrics().widthPixels,
                ViewGroup.LayoutParams.MATCH_PARENT);
        track.addView(page, lp);
    }

    public void setPageVisible(int index, boolean visible) {
        if (index < 0 || index >= track.getChildCount()) return;
        track.getChildAt(index).setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible && currentPage >= getPageCount()) {
            goToPage(Math.max(0, getPageCount() - 1), false);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && w != oldw) {
            for (int i = 0; i < track.getChildCount(); i++) {
                View child = track.getChildAt(i);
                ViewGroup.LayoutParams lp = child.getLayoutParams();
                lp.width = w;
                child.setLayoutParams(lp);
            }
            post(new Runnable() {
                @Override public void run() { goToPage(currentPage, false); }
            });
        }
    }

    @Override
    public void fling(int velocityX) {
        // Disable built-in free-scroll inertia so snap-to-page animation never fights OverScroller
    }

    @Override
    public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) downX = ev.getX();
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) downX = ev.getX();
        if (flingDetector.onTouchEvent(ev)) return true;
        boolean handled = super.onTouchEvent(ev);
        if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
            int w = getWidth();
            if (w > 0) {
                float dx = ev.getX() - downX;
                int target = currentPage;
                if (dx < -w * 0.18f) target = Math.min(getPageCount() - 1, currentPage + 1);
                else if (dx > w * 0.18f) target = Math.max(0, currentPage - 1);
                else target = Math.round((float) getScrollX() / w);
                goToPage(target, true);
            }
        }
        return handled;
    }

    public void goToPage(final int page, final boolean smooth) {
        final int clamped = Math.max(0, Math.min(Math.max(0, getPageCount() - 1), page));
        final int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        currentPage = clamped;
        post(new Runnable() {
            @Override
            public void run() {
                int targetX = clamped * w;
                if (smooth) smoothScrollTo(targetX, 0);
                else scrollTo(targetX, 0);
                if (pageListener != null) pageListener.onPageChanged(clamped);
            }
        });
    }
}
