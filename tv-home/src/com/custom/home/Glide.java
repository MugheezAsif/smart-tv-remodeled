package com.custom.home;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

/**
 * Smooth scrolling for the remote.
 *
 * The stock scroll views only animate when the last scroll ended more than 250 ms ago; pressing
 * faster than that makes them jump. Here the view always glides: it chases a target position
 * every frame, covering a fixed share of the remaining distance (an exponential ease-out). It
 * moves on the very first frame after a press, with no ramp-up, and a new press mid-glide just
 * moves the target, so holding a direction scrolls in one continuous motion.
 */
final class Glide {
    /** Time constant: about 95 % of the way there after 3 x TAU. */
    private static final float TAU_MS = 62f;

    interface Axis {
        int position();
        int max();
        void set(int p);
        void post(Runnable r);
    }

    private final Axis axis;
    private float pos, target;
    private long last;
    private boolean running, setting;

    Glide(Axis axis) { this.axis = axis; }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = AnimationUtils.currentAnimationTimeMillis();
            float dt = Math.max(1f, Math.min(50f, now - last));
            last = now;
            float k = 1f - (float) Math.exp(-dt / TAU_MS);
            pos += (target - pos) * k;
            if (Math.abs(target - pos) < 0.5f) pos = target;
            setting = true;
            axis.set(Math.round(pos));
            setting = false;
            if (pos != target) axis.post(this);
            else running = false;
        }
    };

    /** Where the view is heading (its current position when still). */
    int target() { return running ? Math.round(target) : axis.position(); }

    /** Glide to p (clamped); returns the clamped target. */
    int to(int p) {
        int t = Math.max(0, Math.min(axis.max(), p));
        if (!running) {
            pos = axis.position();
            if (t == Math.round(pos)) return t;
            running = true;
            last = AnimationUtils.currentAnimationTimeMillis() - 8;   // move on this very frame
            target = t;
            frame.run();
        } else {
            target = t;
        }
        return t;
    }

    /** Someone else set the position (a jump): stop chasing. */
    void jumped() {
        if (!setting) running = false;
    }

    /** Target that shows the rect (content coordinates) with margin on each side. */
    int reveal(int start, int end, int size, int margin) {
        int from = target(), to = from + size;
        if (end - start > size - 2 * margin || start - margin < from) return to(start - margin);
        if (end + margin > to) return to(end + margin - size);
        return from;
    }

    // ------------------------------------------------------------------ views

    static final class Vertical extends ScrollView {
        final Glide glide = new Glide(new Axis() {
            @Override public int position() { return getScrollY(); }
            @Override public int max() {
                View c = getChildCount() > 0 ? getChildAt(0) : null;
                return c == null ? 0 : Math.max(0, c.getHeight() - (getHeight() - getPaddingTop() - getPaddingBottom()));
            }
            @Override public void set(int p) { scrollTo(getScrollX(), p); }
            @Override public void post(Runnable r) { postOnAnimation(r); }
        });

        Vertical(Context c) {
            super(c);
            setSmoothScrollingEnabled(false);
        }

        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0) return 0;
            glide.reveal(r.top - getPaddingTop(), r.bottom - getPaddingTop(), getHeight() - getPaddingTop() - getPaddingBottom(), getVerticalFadingEdgeLength());
            return 0;   // the glide does the moving
        }

        @Override public void scrollTo(int x, int y) {
            glide.jumped();
            super.scrollTo(x, y);
        }
    }

    static final class Horizontal extends HorizontalScrollView {
        final Glide glide = new Glide(new Axis() {
            @Override public int position() { return getScrollX(); }
            @Override public int max() {
                View c = getChildCount() > 0 ? getChildAt(0) : null;
                return c == null ? 0 : Math.max(0, c.getWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
            }
            @Override public void set(int p) { scrollTo(p, getScrollY()); }
            @Override public void post(Runnable r) { postOnAnimation(r); }
        });

        /** When false, focus changes don't scroll by themselves (the owner places the view). */
        boolean followFocus = true;

        Horizontal(Context c) {
            super(c);
            setSmoothScrollingEnabled(false);
        }

        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0 || !followFocus) return 0;
            glide.reveal(r.left - getPaddingLeft(), r.right - getPaddingLeft(), getWidth() - getPaddingLeft() - getPaddingRight(), getHorizontalFadingEdgeLength());
            return 0;
        }

        @Override public void scrollTo(int x, int y) {
            glide.jumped();
            super.scrollTo(x, y);
        }
    }
}
