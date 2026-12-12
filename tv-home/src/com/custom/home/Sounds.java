package com.custom.home;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Soft interface sounds, made on the TV from a few sine waves (no sound files): a quiet tick when
 * the selection moves and a gentle two-note "pop" when something opens. Off unless chosen.
 */
final class Sounds {
    private Sounds() {}

    static boolean on;
    private static AudioTrack tick, pop;
    private static long lastTick;

    static void set(boolean enabled) {
        on = enabled;
        if (!on) release();
    }

    /**
     * The TV plays its own click on every key press (Android's "sound effects" setting). With our
     * sounds on, switch that off so the two don't play over each other, and put back what it was
     * when ours are turned off.
     */
    static void stockClicks(android.content.Context c) {
        try {
            if (!android.provider.Settings.System.canWrite(c)) return;
            android.content.ContentResolver cr = c.getContentResolver();
            android.content.SharedPreferences p = Store.prefs(c);
            String key = android.provider.Settings.System.SOUND_EFFECTS_ENABLED;
            if (on) {
                if (!p.contains("stock_clicks_before"))
                    p.edit().putInt("stock_clicks_before", android.provider.Settings.System.getInt(cr, key, 1)).apply();
                android.provider.Settings.System.putInt(cr, key, 0);
            } else if (p.contains("stock_clicks_before")) {
                android.provider.Settings.System.putInt(cr, key, p.getInt("stock_clicks_before", 1));
                p.edit().remove("stock_clicks_before").apply();
            }
        } catch (Throwable ignored) {
            // without permission the TV's click simply stays
        }
    }

    static void tick() {
        if (!on) return;
        long now = System.currentTimeMillis();
        if (now - lastTick < 45) return;   // holding a key: don't machine-gun
        lastTick = now;
        if (tick == null) tick = make(new float[]{2400f}, 0.022f, 0.10f);
        play(tick);
    }

    static void pop() {
        if (!on) return;
        if (pop == null) pop = make(new float[]{880f, 1320f}, 0.09f, 0.14f);
        play(pop);
    }

    /**
     * A soft rising chime for when the TV starts: three bell-like notes that ring into each other.
     * Made once, played once, then freed.
     */
    static void chime() {
        if (!on) return;
        Store.BG.execute(() -> {
            try {
                int rate = 48000;
                float[] notes = {523.25f, 659.25f, 783.99f, 1046.5f};
                float[] at = {0f, 0.14f, 0.28f, 0.46f};
                int len = (int) (rate * 2.2f);
                short[] pcm = new short[len];
                for (int i = 0; i < len; i++) {
                    double t = i / (double) rate, v = 0;
                    for (int n = 0; n < notes.length; n++) {
                        double u = t - at[n];
                        if (u < 0) continue;
                        double env = Math.exp(-u * 2.6) * Math.min(1.0, u * 200);
                        v += env * (Math.sin(2 * Math.PI * notes[n] * u) + 0.18 * Math.sin(4 * Math.PI * notes[n] * u));
                    }
                    pcm[i] = (short) (Math.max(-1, Math.min(1, v * 0.07)) * Short.MAX_VALUE);
                }
                AudioTrack t = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(pcm.length * 2)
                        .build();
                t.write(pcm, 0, pcm.length);
                t.play();
                Store.UI.postDelayed(t::release, 2600);
            } catch (Throwable ignored) { }
        });
    }

    private static void play(AudioTrack t) {
        if (t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.play();
        } catch (Throwable ignored) { }
    }

    /** Notes played one after another, each fading out quickly. */
    private static AudioTrack make(float[] notes, float seconds, float level) {
        try {
            int rate = 48000;
            int per = (int) (rate * seconds / notes.length);
            short[] pcm = new short[per * notes.length];
            for (int n = 0; n < notes.length; n++) {
                for (int i = 0; i < per; i++) {
                    double t = i / (double) rate;
                    double env = Math.exp(-t * 90.0 / Math.max(1, notes.length)) * Math.min(1.0, i / 48.0);
                    pcm[n * per + i] = (short) (Math.sin(2 * Math.PI * notes[n] * t) * env * level * Short.MAX_VALUE);
                }
            }
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            t.write(pcm, 0, pcm.length);
            return t;
        } catch (Throwable e) {
            return null;
        }
    }

    static void release() {
        if (tick != null) tick.release();
        if (pop != null) pop.release();
        tick = null;
        pop = null;
    }
}
