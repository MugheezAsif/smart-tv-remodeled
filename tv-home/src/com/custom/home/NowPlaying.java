package com.custom.home;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.List;

/**
 * Follows the media app that is playing (or paused most recently) through Android's media
 * sessions. Needs the home screen to be allowed as a notification listener; without it the
 * widget says so instead of failing.
 */
final class NowPlaying {

    interface Listener { void onNowPlaying(); }

    private final Context c;
    private final Listener listener;
    private MediaSessionManager msm;
    private MediaController controller;
    private boolean allowed = true;
    private boolean started;

    String title, artist, appLabel, pkg;
    Bitmap art;
    private Bitmap artSource;
    boolean playing;
    long duration, position, positionAt;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { read(); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { read(); }
        @Override public void onSessionDestroyed() { pick(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = list -> pick();

    NowPlaying(Context c, Listener l) {
        this.c = c.getApplicationContext();
        this.listener = l;
    }

    boolean allowed() { return allowed; }

    boolean hasMedia() { return controller != null && title != null; }

    void start() {
        if (started) return;
        started = true;
        try {
            msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            msm.addOnActiveSessionsChangedListener(sessions, component(), Store.UI);
            allowed = true;
        } catch (SecurityException e) {
            allowed = false;
        }
        pick();
    }

    void stop() {
        if (!started) return;
        started = false;
        try { if (msm != null) msm.removeOnActiveSessionsChangedListener(sessions); } catch (Exception ignored) { }
        setController(null);
    }

    private ComponentName component() { return new ComponentName(c, MediaListener.class); }

    /** Prefer a session that is playing; otherwise the first one with something loaded. */
    private void pick() {
        if (!started || msm == null) { listener.onNowPlaying(); return; }
        MediaController best = null;
        try {
            List<MediaController> list = msm.getActiveSessions(component());
            for (MediaController m : list) {
                if (m.getPackageName().equals("com.android.bluetooth")) continue;
                PlaybackState s = m.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = m; break; }
                if (best == null && hasTitle(m)) best = m;
            }
            allowed = true;
        } catch (SecurityException e) {
            allowed = false;
        }
        setController(best);
    }

    private static boolean hasTitle(MediaController m) {
        MediaMetadata md = m.getMetadata();
        return md != null && text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE) != null;
    }

    private void setController(MediaController m) {
        if (controller != null && (m == null || !controller.getSessionToken().equals(m.getSessionToken()))) {
            controller.unregisterCallback(cb);
        } else if (controller != null) {
            read();
            return;
        }
        controller = m;
        if (m != null) {
            m.registerCallback(cb, Store.UI);
            pkg = m.getPackageName();
            try {
                appLabel = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString();
            } catch (Exception e) {
                appLabel = pkg;
            }
        }
        read();
    }

    private void read() {
        if (controller == null) {
            title = artist = null;
            art = null;
            playing = false;
            listener.onNowPlaying();
            return;
        }
        MediaMetadata md = controller.getMetadata();
        String newTitle = null, newArtist = null;
        Bitmap newArt = null;
        if (md != null) {
            newTitle = text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
            newArtist = text(md, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST);
            if (newArtist == null) newArtist = text(md, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_ALBUM);
            newArt = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (newArt == null) newArt = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (newArt == null) newArt = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        }
        if (newArt == null) { art = null; artSource = null; }
        else if (newArt != artSource) { artSource = newArt; art = shrink(newArt); }
        title = newTitle;
        artist = newArtist;
        PlaybackState s = controller.getPlaybackState();
        playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        position = s != null ? s.getPosition() : 0;
        positionAt = s != null ? s.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
        listener.onNowPlaying();
    }

    /** Small copy of the artwork; the original can be a 1000-pixel image. */
    private static Bitmap shrink(Bitmap b) {
        try {
            int max = Ui.dp(64);
            if (b.getWidth() <= max && b.getHeight() <= max) return b;
            float k = max / (float) Math.max(b.getWidth(), b.getHeight());
            return Bitmap.createScaledBitmap(b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b,
                    Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
        } catch (Throwable e) {
            return null;
        }
    }

    private static String text(MediaMetadata md, String a, String b) {
        CharSequence s = md.getText(a);
        if (s == null || s.length() == 0) s = md.getText(b);
        return s == null || s.length() == 0 ? null : s.toString();
    }

    /** Position now, counting time since the last report while playing. */
    long positionNow() {
        if (!playing) return position;
        return position + (SystemClock.elapsedRealtime() - positionAt);
    }

    void playPause() {
        if (controller == null) return;
        if (playing) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
    }

    /** Jump within the track; the position shows the new place at once. */
    void seekTo(long ms) {
        if (controller == null) return;
        ms = Math.max(0, duration > 0 ? Math.min(duration - 500, ms) : ms);
        controller.getTransportControls().seekTo(ms);
        position = ms;
        positionAt = SystemClock.elapsedRealtime();
    }

    /** Flip play/pause on screen straight away; the app's own report follows. */
    void toggleNow() {
        position = positionNow();
        positionAt = SystemClock.elapsedRealtime();
        playPause();
        playing = !playing;
    }

    void next() { if (controller != null) controller.getTransportControls().skipToNext(); }

    void previous() { if (controller != null) controller.getTransportControls().skipToPrevious(); }
}
