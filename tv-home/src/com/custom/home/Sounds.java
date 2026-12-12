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

    /** "soft" (made here from sine waves) or "tap" (a recorded button tap, assets/sounds/tap.wav). */
    private static String style = "soft";

    static void set(boolean enabled) {
        on = enabled;
        if (!on) release();
    }

    /** Read the Interface sounds setting: Off, Soft or Tap. */
    static void configure(android.content.Context c) {
        String v = Prefs.get(c, Prefs.SOUNDS);
        boolean enabled = !v.equals("off");
        if (!v.equals(style) || enabled != on) release();
        style = v.equals("tap") || v.equals("bubble") ? v : "soft";
        on = enabled;
        if (on && style.equals("tap")) {
            final android.content.Context app = c.getApplicationContext();
            Store.BG.execute(() -> { AudioTrack t = fromAsset(app, "sounds/tap.wav"); Store.UI.post(() -> {
                if (on && style.equals("tap") && tick == null) { tick = t; pop = null; } else if (t != null) t.release();
            }); });
        }
    }

    /** A 16‑bit PCM WAV from the app's assets, ready to play instantly. */
    private static AudioTrack fromAsset(android.content.Context c, String name) {
        try (java.io.InputStream in = c.getAssets().open(name)) {
            byte[] all = new byte[in.available()];
            int got = 0, n;
            while (got < all.length && (n = in.read(all, got, all.length - got)) > 0) got += n;
            java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(all).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int channels = b.getShort(22), rate = b.getInt(24);
            int pos = 12, dataAt = -1, dataLen = 0;
            while (pos + 8 <= all.length) {   // find the "data" chunk
                String id = new String(all, pos, 4, "US-ASCII");
                int len = b.getInt(pos + 4);
                if (id.equals("data")) { dataAt = pos + 8; dataLen = Math.min(len, all.length - dataAt); break; }
                pos += 8 + len;
            }
            if (dataAt < 0) return null;
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(channels == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(dataLen)
                    .build();
            t.write(all, dataAt, dataLen);
            t.setVolume(0.08f);   // the recording is loud: keep it a faint tap
            return t;
        } catch (Throwable e) {
            return null;
        }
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
        if (tick == null && style.equals("bubble")) tick = bubble(1.0f);
        if (tick == null) {
            if (style.equals("tap")) return;   // still loading
            tick = make(new float[]{2400f}, 0.022f, 0.10f);
        }
        play(tick);
    }

    static void pop() {
        if (!on) return;
        if (style.equals("tap")) { lastTick = System.currentTimeMillis(); play(tick); return; }   // the same tap for OK
        if (style.equals("bubble")) {
            if (pop == null) pop = bubble(0.8f);   // a slightly deeper bubble for OK
            lastTick = System.currentTimeMillis();
            play(pop);
            return;
        }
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

    /**
     * A small bubble pop: a sine whose pitch rises quickly (like a bubble bursting) with a soft
     * start and a fast fade. pitch scales the whole sweep (1 = normal, lower = deeper).
     */
    private static AudioTrack bubble(float pitch) {
        try {
            int rate = 48000;
            int len = (int) (rate * 0.06f);
            short[] pcm = new short[len];
            double phase = 0;
            for (int i = 0; i < len; i++) {
                double t = i / (double) rate;
                double f = pitch * (380 + 1500 * (1 - Math.exp(-t * 55)));   // 380 Hz rising to ~1.9 kHz
                phase += 2 * Math.PI * f / rate;
                double env = Math.min(1.0, i / (rate * 0.003)) * Math.exp(-t * 70);
                pcm[i] = (short) (Math.sin(phase) * env * 0.07 * Short.MAX_VALUE);
            }
            AudioTrack tr = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            tr.write(pcm, 0, pcm.length);
            return tr;
        } catch (Throwable e) {
            return null;
        }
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
