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

    // ---------------------------------------------------------------- video wallpaper

    /** The video in use, or null for photos. */
    private VideoWall.Clip video;
    private java.io.File videoFile;
    private VideoWall.Player player;
    /** Short messages for the user (download progress); set by Home. */
    java.util.function.Consumer<String> status;
    private int videoToken;

    /** Play a video wallpaper (id from videos.json), or "off" for photos. */
    void setVideo(String id) {
        VideoWall.Clip k = id == null || id.equals("off") ? null : VideoWall.find(getContext(), id);
        if (k == video && (k == null || (player != null && VideoWall.file(getContext(), k).equals(videoFile)))) return;
        final int token = ++videoToken;
        video = k;
        if (k == null) {
            videoFile = null;
            if (player != null) { player.stop(); removeView(player.view); player = null; }
            // Back to photos: keep the clip's still up for a moment and bring in the next photo
            // straight away. (Going through showNext could be turned away by a fade still in
            // progress, leaving the still on screen for good.)
            if (fading) endFade(1 - front);
            views[front].animate().cancel();
            views[front].setAlpha(1f);
            current = null;
            Photos.Photo p = photos.next(null);
            if (p != null) load(p, false);
            return;
        }
        ui.removeCallbacks(advance);
        final Context app = getContext().getApplicationContext();
        final boolean need = !VideoWall.have(app, k);
        videoFile = VideoWall.file(app, k);
        if (need && status != null) status.accept("Downloading the video “" + k.title + "”…");
        loader.execute(() -> {
            final int[] shown = {-1};
            boolean ok = VideoWall.download(app, k, pc -> {
                if (pc >= 0 && pc / 25 != shown[0] && pc < 100) {
                    shown[0] = pc / 25;
                    if (pc >= 25 && status != null) ui.post(() -> status.accept("Downloading “" + k.title + "”: " + pc + "%"));
                }
            });
            final java.io.File f = VideoWall.file(app, k);
            Bitmap still = VideoWall.poster(app, k, 1);
            final Bitmap poster = !ok ? null : still != null ? still : VideoWall.poster(f);
            final Bitmap[] sharp = new Bitmap[1];
            final Bitmap b = poster != null ? prepare(sharp, poster) : null;
            Bitmap small = b != null && sharp[0] != null ? Bitmap.createScaledBitmap(sharp[0], 240, 135, true) : null;
            final Bitmap blur = small != null ? Blur.glass(small, 240, 135, 9) : null;
            ui.post(() -> {
                if (token != videoToken || !isAttachedToWindow()) return;
                if (!ok || b == null) {
                    if (status != null) status.accept("Couldn't get the video. Check the internet and try again.");
                    video = null;
                    if (running) showNext(false);
                    return;
                }
                if (need && status != null) status.accept("“" + k.title + "” is ready");
                currentSharp = sharp[0];
                present(new Photos.Photo("video:" + k.id, "day", "Pexels"), b, blur, true);
                if (player == null) {
                    player = new VideoWall.Player(getContext());
                    // Under the photos: the still covers the video until its first frame is up.
                    addView(player.view, 0, new LayoutParams(-1, -1));
                }
                player.onFirstFrame = () -> ui.post(() -> {
                    if (video != k) return;
                    // Finish any cross-fade first: cancelling it would leave the photos stuck mid-fade.
                    if (fading) endFade(1 - front);
                    views[front].animate().alpha(0f).setDuration(500).start();
                });
                player.play(f);
                if (!running) player.pause();
            });
        });
    }

    boolean hasVideo() { return video != null; }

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
        if (video != null) {
            if (player != null && bitmaps[front] != null) { player.resume(); return; }
            VideoWall.Clip k = video;
            video = null;
            setVideo(k.id);
            return;
        }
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
        if (player != null) player.pause();
    }

    /** Free the big photos when Android needs memory; they reload on the next start(). */
    void release() {
        stop();
        if (player != null) { player.stop(); removeView(player.view); player = null; }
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
    void configure(String set, long everyMs, boolean zoom, String pinned) {
        boolean changed = !set.equals(photos.set) || !java.util.Objects.equals(pinned, photos.pinned);
        photos.setSet(getContext(), set);
        photos.pinned = pinned;
        intervalMs = everyMs;
        motion = zoom && !Ui.reduceMotion;
        if (video != null) return;   // the video stays until it is switched off
        if (changed) { showNext(false); return; }
        if (running) schedule();
    }

    /** Photos from the phone changed: show the newest one now when that set is in use. */
    void photosChanged() {
        if (photos.set.equals("mine")) { photos.setSet(getContext(), "auto"); configure("mine", intervalMs, motion, photos.pinned); }
    }

    void showNext(boolean immediate) {
        if (video != null) return;
        if (loading || fading) {   // busy with the last change: try again shortly, never just drop it
            ui.removeCallbacks(advance);
            ui.postDelayed(advance, 2500);
            return;
        }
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
        v.animate().alpha(1f).setDuration(immediate ? 700 : 1800).setInterpolator(null).withEndAction(() -> endFade(back)).start();
        if (listener != null) listener.onWallpaper(blur, p);
        schedule();
    }

    /** The cross-fade is over (or cut short): drop the old photo. */
    private void endFade(int back) {
        if (!fading) return;
        int old = 1 - back;
        if (drift[old] != null) drift[old].cancel();
        views[old].animate().cancel();
        views[old].setImageDrawable(null);
        views[old].setAlpha(0f);
        if (bitmaps[old] != null) bitmaps[old].recycle();
        bitmaps[old] = null;
        front = back;
        fading = false;
    }

    private void schedule() {
        ui.removeCallbacks(advance);
        if (running && video == null && photos.pinned == null) ui.postDelayed(advance, intervalMs);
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
