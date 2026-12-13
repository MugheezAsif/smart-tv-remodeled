package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Video wallpapers. A clip is downloaded once into the app's own storage, then plays silently on
 * a loop on a SurfaceView. A SurfaceView gets the TV's video plane, which reaches the panel at
 * the full 3840 x 2160 (the interface itself is drawn at 1920 x 1080).
 */
final class VideoWall {
    static final class Clip {
        final String id, title, url, url4k, page, tag;
        final int fps;
        Clip(String id, String title, String url, String url4k, String page, int fps, String tag) {
            this.id = id; this.title = title; this.url = url; this.url4k = url4k; this.page = page; this.fps = fps; this.tag = tag;
        }
    }

    /**
     * "smooth" plays the 1080p file, which the TV's video hardware scales to the 4K panel; "4k"
     * plays the full 3840 x 2160 file. On this TV, decoding 4K video leaves the graphics too little
     * memory bandwidth, and moving around Home stutters, so smooth is the default.
     */
    static boolean uhd(Context c) { return Prefs.is(c, Prefs.WP_VIDEO_Q, "4k"); }

    private static List<Clip> clips;

    static synchronized List<Clip> clips(Context c) {
        if (clips != null) return clips;
        clips = new ArrayList<>();
        try (InputStream in = c.getAssets().open("videos.json")) {
            byte[] b = new byte[in.available()];
            int n = 0;
            while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            JSONArray a = new JSONArray(new String(b, 0, n, "UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                clips.add(new Clip(o.getString("id"), o.getString("title"), o.getString("url"), o.optString("url4k", o.getString("url")),
                        o.optString("page"), o.optInt("fps", 30), o.optString("tag", "forest")));
            }
        } catch (Exception ignored) { }
        return clips;
    }

    static Clip find(Context c, String id) {
        for (Clip k : clips(c)) if (k.id.equals(id)) return k;
        return null;
    }

    static File file(Context c, Clip k) {
        File dir = new File(c.getExternalFilesDir(null), "videos");
        dir.mkdirs();
        return new File(dir, k.id + (uhd(c) ? "-4k" : "") + ".mp4");
    }

    static boolean have(Context c, Clip k) { return file(c, k).length() > 0; }

    interface Progress { void at(int percent); }

    /** Download on the calling (background) thread. True when the file is ready. */
    static boolean download(Context c, Clip k, Progress p) {
        // One download per file at a time: the background fetch and a choice in Customise can overlap.
        synchronized (("video:" + k.id + uhd(c)).intern()) {
            return fetch(c, k, p);
        }
    }

    private static boolean fetch(Context c, Clip k, Progress p) {
        File out = file(c, k), tmp = new File(out.getPath() + ".part");
        if (out.length() > 0) return true;
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(uhd(c) ? k.url4k : k.url).openConnection();
            h.setConnectTimeout(15_000);
            h.setReadTimeout(30_000);
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; TV) CustomHome");
            long total = h.getContentLengthLong(), got = 0;
            int last = -1;
            try (InputStream in = h.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[256 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    fo.write(buf, 0, n);
                    got += n;
                    int pc = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pc != last && p != null) { last = pc; p.at(pc); }
                }
            }
            if (total > 0 && got != total) { tmp.delete(); return false; }
            // A copy pushed from a computer (load-videos.sh) while this downloaded wins: it is HEVC.
            if (out.length() > 0) { tmp.delete(); return true; }
            return tmp.renameTo(out);
        } catch (Exception e) {
            tmp.delete();
            return false;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /**
     * The clip's first frame, shipped with the app (assets/videos/ID.jpg, 1920 x 1080): the still
     * shown until the video starts, the glass's source, and the picture card in Customise.
     * sample 1 for full size, 4 for a card.
     */
    static Bitmap poster(Context c, Clip k, int sample) {
        try (InputStream in = c.getAssets().open("videos/" + k.id + ".jpg")) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inMutable = true;
            return android.graphics.BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- downloading every clip ahead

    private static final java.util.concurrent.ExecutorService fetcher = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "video-fetch");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static volatile boolean fetching;
    static volatile int ready, total;

    /**
     * Fetch every clip in the chosen quality in the background, so any of them plays at once when
     * picked. Called when Home starts and when the quality changes; files already here are skipped.
     */
    static void prefetchAll(Context c) {
        final Context app = c.getApplicationContext();
        if (fetching) return;
        fetching = true;
        fetcher.execute(() -> {
            try {
                List<Clip> all = clips(app);
                total = all.size();
                // A few passes: if the quality changes half way, the clips already passed are fetched again.
                for (int pass = 0; pass < 3; pass++) {
                    int n = 0;
                    for (Clip k : all) if (have(app, k)) n++;
                    ready = n;
                    if (n == all.size()) break;
                    for (Clip k : all) {
                        if (have(app, k)) continue;
                        if (download(app, k, null)) ready = Math.min(all.size(), ready + 1);
                        Store.changed("videos");
                    }
                }
            } finally {
                fetching = false;
                Store.changed("videos");
            }
        });
    }

    /** The first frame from the file itself, when no still ships with the app. */
    static Bitmap poster(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            Bitmap b = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1920, 1080);
            if (b == null) return null;
            if (b.getWidth() != 1920 || b.getHeight() != 1080) {
                Bitmap s = Bitmap.createScaledBitmap(b, 1920, 1080, true);
                if (s != b) b.recycle();
                b = s;
            }
            return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, true);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    // ---------------------------------------------------------------- the player

    /** A looping, silent player on a SurfaceView. Calls back once the first frame is on screen. */
    static final class Player implements SurfaceHolder.Callback {
        final SurfaceView view;
        private MediaPlayer mp;
        private Tunnel tunnel;
        private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
        private File file;
        private boolean surface, wantPlay;
        Runnable onFirstFrame;

        Player(Context c) {
            view = new SurfaceView(c);
            view.getHolder().addCallback(this);
        }

        void play(File f) {
            close();
            file = f;
            wantPlay = true;
            open();
        }

        void pause() {
            wantPlay = false;
            if (tunnel != null) tunnel.pause();
            try { if (mp != null && mp.isPlaying()) mp.pause(); } catch (Exception ignored) { }
        }

        void resume() {
            wantPlay = true;
            if (tunnel != null) tunnel.resume();
            else if (mp == null) open();
            else try { mp.start(); } catch (Exception ignored) { }
        }

        void stop() {
            wantPlay = false;
            file = null;
            close();
        }

        private void open() {
            if (!surface || file == null || mp != null || tunnel != null) return;
            // The tunneled path first: frames go straight to the video hardware (smooth in 4K).
            Tunnel t = new Tunnel(view.getContext(), file, view.getHolder().getSurface());
            final Runnable first = onFirstFrame;
            final boolean[] fired = {false};
            Runnable once = () -> ui.post(() -> {
                if (fired[0] || tunnel == null) return;
                fired[0] = true;
                if (first != null) first.run();
            });
            t.onFirstFrame = once;
            if (t.start()) {
                android.util.Log.i("Tunnel", "tunneled " + file.getName());
                tunnel = t;
                ui.postDelayed(once, 1500);   // in case the TV doesn't report rendered frames
                if (!wantPlay) t.pause();
                return;
            }
            try {
                MediaPlayer m = new MediaPlayer();
                m.setDataSource(file.getPath());
                m.setSurface(view.getHolder().getSurface());
                m.setLooping(true);
                m.setVolume(0f, 0f);
                m.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                m.setOnInfoListener((p, what, extra) -> {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && onFirstFrame != null) onFirstFrame.run();
                    return false;
                });
                m.setOnErrorListener((p, what, extra) -> { close(); return true; });
                m.setOnPreparedListener(p -> { if (wantPlay) p.start(); });
                m.prepareAsync();
                mp = m;
            } catch (Exception e) {
                close();
            }
        }

        private void close() {
            if (tunnel != null) { tunnel.release(); tunnel = null; }
            if (mp != null) {
                try { mp.release(); } catch (Exception ignored) { }
                mp = null;
            }
        }

        @Override public void surfaceCreated(SurfaceHolder h) { surface = true; if (wantPlay) open(); }
        @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) { }
        @Override public void surfaceDestroyed(SurfaceHolder h) { surface = false; close(); }
    }
}
