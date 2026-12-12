package com.custom.home;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The living wallpaper: one large photo that slowly zooms and drifts, then crossfades to the next.
 * Only the photo on screen (plus the incoming one during a fade) is kept in memory.
 */
public class WallpaperView extends FrameLayout {

    interface Listener {
        void onWallpaper(Bitmap blur, Photos.Photo photo);
    }

    private final ImageView[] views = new ImageView[2];
    private final Bitmap[] bitmaps = new Bitmap[2];
    private final Animator[] drift = new Animator[2];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Random rnd = new Random();
    private final Photos photos;

    private int front = 0;
    private boolean running, loading, fading;
    private Photos.Photo current;
    private Bitmap currentBlur;
    private Bitmap currentSharp;

    /** The nearly sharp copy of the wallpaper on screen, for Liquid glass. */
    Bitmap sharp() { return currentSharp; }
    private Listener listener;
    long intervalMs = 120_000;
    boolean motion = true;

    private final Runnable advance = () -> showNext(false);

    public WallpaperView(Context c) {
        super(c);
        photos = new Photos(c);
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(c);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            addView(v, new LayoutParams(-1, -1));
            views[i] = v;
        }
        setBackgroundColor(Ui.BASE);
    }

    void setListener(Listener l) {
        listener = l;
        if (l != null && currentBlur != null) l.onWallpaper(currentBlur, current);
    }

    /** Called when the home screen becomes visible. */
    void start() {
        running = true;
        if (bitmaps[front] == null) {
            if (current != null) load(current, true);
            else showNext(true);
        } else {
            schedule();
        }
    }

    /** Called when another app opens: freeze everything, use no CPU. */
    void stop() {
        running = false;
        ui.removeCallbacks(advance);
    }

    /** Free the big photos when Android needs memory; they reload on the next start(). */
    void release() {
        stop();
        for (int i = 0; i < 2; i++) {
            if (drift[i] != null) drift[i].cancel();
            views[i].animate().cancel();
            views[i].setImageDrawable(null);
            views[i].setAlpha(0f);
            if (bitmaps[i] != null) bitmaps[i].recycle();
            bitmaps[i] = null;
        }
        fading = false;
    }

    void shutdown() {
        release();
        loader.shutdownNow();
    }

    /** Apply the wallpaper settings; a different set of photos changes the picture now. */
    void configure(String set, long everyMs, boolean zoom) {
        boolean changed = !set.equals(photos.set);
        photos.setSet(getContext(), set);
        intervalMs = everyMs;
        motion = zoom && !Ui.reduceMotion;
        if (changed && current != null) { showNext(false); return; }
        if (running) schedule();
    }

    /** Photos from the phone changed: show the newest one now when that set is in use. */
    void photosChanged() {
        if (photos.set.equals("mine")) { photos.setSet(getContext(), "auto"); configure("mine", intervalMs, motion); }
    }

    void showNext(boolean immediate) {
        if (loading || fading) return;
        Photos.Photo p = photos.next(current != null ? current.id : null);
        if (p == null) return;
        load(p, immediate);
    }

    private void load(final Photos.Photo p, final boolean immediate) {
        loading = true;
        final Context ctx = getContext().getApplicationContext();
        try {
            loader.execute(() -> {
                final Bitmap[] sharp = new Bitmap[1];
                final Bitmap b = prepare(sharp, p.file != null ? Photos.decodeFile(p.file, false)
                        : Photos.decode(ctx, p.id, 2, Bitmap.Config.ARGB_8888));
                Bitmap small = p.file != null ? Photos.decodeFile(p.file, true)
                        : Photos.decode(ctx, p.id, 16, Bitmap.Config.ARGB_8888);
                final Bitmap blur = small != null ? Blur.glass(small, 240, 135, 9) : null;
                if (small != null) small.recycle();
                ui.post(() -> {
                    loading = false;
                    if (b == null || !isAttachedToWindow()) return;
                    currentSharp = sharp[0];
                    present(p, b, blur, immediate);
                });
            });
        } catch (Exception e) {
            loading = false;   // executor shut down
        }
    }

    /** Optional shading painted into the photo once, so it costs nothing per frame. */
    interface Shade { void paint(android.graphics.Canvas c, int w, int h); }
    Shade shade;

    /** Paint the shading into the photo, then move it to GPU-only memory. */
    private Bitmap prepare(Bitmap[] sharp, Bitmap argb) {
        if (argb == null) return null;
        Bitmap work = argb.isMutable() ? argb : argb.copy(Bitmap.Config.ARGB_8888, true);
        if (work != argb) argb.recycle();
        if (shade != null) shade.paint(new android.graphics.Canvas(work), work.getWidth(), work.getHeight());
        // A barely softened copy for Liquid glass, which shows the picture behind almost sharp.
        try { sharp[0] = Blur.glass(work, 960, 540, 1); } catch (Throwable e) { sharp[0] = null; }
        Bitmap hw = work.copy(Bitmap.Config.HARDWARE, false);
        if (hw == null) return work;
        work.recycle();
        return hw;
    }

    private void present(Photos.Photo p, Bitmap b, Bitmap blur, boolean immediate) {
        final int back = 1 - front;
        final ImageView v = views[back];
        if (drift[back] != null) drift[back].cancel();
        v.setImageBitmap(b);
        bitmaps[back] = b;
        v.setAlpha(0f);
        v.bringToFront();
        settle(back, immediate);
        current = p;
        currentBlur = blur;
        fading = true;
        v.animate().alpha(1f).setDuration(immediate ? 700 : 1800).setInterpolator(null).withEndAction(() -> {
            int old = front;
            if (drift[old] != null) drift[old].cancel();
            views[old].setImageDrawable(null);
            views[old].setAlpha(0f);
            if (bitmaps[old] != null) bitmaps[old].recycle();
            bitmaps[old] = null;
            front = back;
            fading = false;
        }).start();
        if (listener != null) listener.onWallpaper(blur, p);
        schedule();
    }

    private void schedule() {
        ui.removeCallbacks(advance);
        if (running) ui.postDelayed(advance, intervalMs);
    }

    /**
     * The new photo arrives slightly zoomed and settles into place while it fades in, then holds
     * perfectly still: a still screen costs no CPU at all on this TV.
     */
    private void settle(int i, boolean immediate) {
        ImageView v = views[i];
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        if (!motion || immediate) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        float w = getWidth() > 0 ? getWidth() : Ui.dp(960);
        float h = getHeight() > 0 ? getHeight() : Ui.dp(540);
        v.setScaleX(1.05f);
        v.setScaleY(1.05f);
        v.setTranslationX((rnd.nextBoolean() ? 1 : -1) * w * 0.012f);
        v.setTranslationY((rnd.nextBoolean() ? 1 : -1) * h * 0.008f);
        AnimatorSet s = new AnimatorSet();
        s.playTogether(
                ObjectAnimator.ofFloat(v, View.SCALE_X, 1.05f, 1f),
                ObjectAnimator.ofFloat(v, View.SCALE_Y, 1.05f, 1f),
                ObjectAnimator.ofFloat(v, View.TRANSLATION_X, v.getTranslationX(), 0f),
                ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, v.getTranslationY(), 0f));
        s.setDuration(3200);
        s.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        s.start();
        drift[i] = s;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ui.removeCallbacksAndMessages(null);
    }
}
