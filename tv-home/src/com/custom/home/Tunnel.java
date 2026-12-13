package com.custom.home;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Tunneled video playback, the path streaming apps use for 4K: the decoder hands frames straight
 * to the TV's video hardware, so no full-size picture is copied through memory for every frame.
 * (The plain MediaPlayer path copies each 4K frame, and on this TV that slows the graphics down
 * enough to make Home stutter.)
 *
 * Tunneled video normally keeps time by an audio clock; this TV's decoder can run free instead,
 * so no audio track is needed (the silent-audio clock stays here, switched off, as a fallback).
 * The clip loops by restarting the file and carrying its timestamps on.
 */
final class Tunnel {
    private final Context ctx;
    private final File file;
    private final Surface surface;
    private MediaCodec codec;
    private AudioTrack audio;
    private Thread feeder, ticker;
    private volatile boolean alive, paused;
    Runnable onFirstFrame;
    /** Off: the decoder runs free on its own clock (vendor.tunnel.video-free-run). */
    private static final boolean USE_AUDIO_CLOCK = false;

    Tunnel(Context c, File f, Surface s) { ctx = c.getApplicationContext(); file = f; surface = s; }

    /** Set up and start. False if this TV can't tunnel this file; then nothing is left running. */
    boolean start() {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(file.getPath());
            int track = -1;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { track = i; break; }
            }
            if (track < 0) { android.util.Log.w("Tunnel", "no video track"); ex.release(); return false; }
            ex.selectTrack(track);
            MediaFormat f = ex.getTrackFormat(track);
            int session = ((AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
            f.setFeatureEnabled(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback, true);
            f.setInteger(MediaFormat.KEY_AUDIO_SESSION_ID, session);
            String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(f);
            // The advertised limits stop short of some 4K 60 fps clips that the hardware plays
            // fine, so failing the strict match, take the tunnel-capable decoder by name.
            if (name == null) name = tunnelDecoder(f.getString(MediaFormat.KEY_MIME));
            if (name == null) { android.util.Log.w("Tunnel", "no tunneled decoder for " + f); ex.release(); return false; }
            // This TV's decoder can run tunneled video on its own clock: no audio needed.
            f.setInteger("vendor.tunnel.video-free-run", 1);

            if (USE_AUDIO_CLOCK) audio = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .setFlags(AudioAttributes.FLAG_HW_AV_SYNC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setSessionId(session)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(48000 * 4 / 5)   // 200 ms
                    .build();
            if (audio != null) audio.setVolume(0f);

            codec = MediaCodec.createByCodecName(name);
            codec.setOnFrameRenderedListener((c, pts, ns) -> {
                Runnable r = onFirstFrame;
                onFirstFrame = null;
                if (r != null) r.run();
            }, null);
            codec.configure(f, surface, null, 0);
            codec.start();
            if (audio != null) audio.play();
            alive = true;

            final long durationUs = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
            final boolean avc = "video/avc".equals(f.getString(MediaFormat.KEY_MIME));
            double fps = measureFps(ex);
            if (fps < 10 || fps > 120) {
                fps = 30;
                try { if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) fps = f.getNumber(MediaFormat.KEY_FRAME_RATE).doubleValue(); } catch (Exception ignored) { }
            }
            final double rate = fps;
            feeder = new Thread(() -> feed(ex, durationUs, avc, rate), "video-feed");
            feeder.start();
            if (audio != null) { ticker = new Thread(this::tick, "video-clock"); ticker.start(); }
            return true;
        } catch (Throwable e) {
            android.util.Log.w("Tunnel", "tunnel failed", e);
            alive = false;
            release();
            ex.release();
            return false;
        }
    }

    private static String tunnelDecoder(String mime) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (i.isEncoder() || !i.isHardwareAccelerated()) continue;
            for (String t : i.getSupportedTypes()) {
                if (!t.equalsIgnoreCase(mime)) continue;
                try {
                    if (i.getCapabilitiesForType(t).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback)
                            && !i.getCapabilitiesForType(t).isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback))
                        return i.getName();
                } catch (Exception ignored) { }
            }
        }
        return null;
    }

    /**
     * Feeds the compressed video at the clip's own pace. Running free, the decoder shows each frame
     * as soon as it is decoded, so the pace is set here: frame k goes in at start + k frames.
     * If decoding falls behind (60 fps clips in 4K are more than this TV decodes), frames that no
     * other frame depends on are skipped, so the clip keeps its real speed without glitches.
     * The clip loops with timestamps that keep counting up.
     */
    private void feed(MediaExtractor ex, long durationUs, boolean avc, double fps) {
        final long frameNs = (long) (1e9 / fps);
        long offset = 0, last = 0, since = System.nanoTime(), k = 0;
        long t0 = System.nanoTime();
        int frames = 0, skipped = 0;
        ByteBuffer probe = null;
        try {
            while (alive) {
                if (paused) {
                    Thread.sleep(50);
                    if (!paused) t0 = System.nanoTime() - k * frameNs;   // pick up where it stopped
                    continue;
                }
                long due = t0 + k * frameNs, now = System.nanoTime();
                if (now < due) { long w = due - now; Thread.sleep(w / 1_000_000, (int) (w % 1_000_000)); }
                else if (avc && now - due > frameNs) {
                    if (probe == null) probe = ByteBuffer.allocateDirect(8 << 20);
                    if (disposable(ex, probe)) {
                        k++;
                        skipped++;
                        ex.advance();   // at the end, the next read loops the clip
                        continue;
                    }
                }
                if (now - due > 20 * frameNs) t0 = now - k * frameNs;   // far behind (a stall): start the pace again
                int i = codec.dequeueInputBuffer(50_000);
                if (i < 0) continue;
                ByteBuffer b = codec.getInputBuffer(i);
                int n = ex.readSampleData(b, 0);
                if (n < 0) {
                    // End of the clip: start it again, a frame after the last one.
                    offset += Math.max(durationUs, last + 33_000 - offset);
                    ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                    codec.queueInputBuffer(i, 0, 0, offset, 0);
                    continue;
                }
                last = offset + ex.getSampleTime();
                codec.queueInputBuffer(i, 0, n, last, 0);
                ex.advance();
                k++;
                if (++frames == 300) {
                    long t = System.nanoTime();
                    android.util.Log.i("Tunnel", String.format(java.util.Locale.US, "%.1f fps shown, %d skipped (%s, %.0f fps clip)",
                            frames * 1e9 / (t - since), skipped, file.getName(), fps));
                    frames = 0;
                    skipped = 0;
                    since = t;
                }
            }
        } catch (Throwable e) {
            if (alive) android.util.Log.w("Tunnel", "feed stopped", e);
        } finally {
            ex.release();
        }
    }

    /**
     * The clip's real frame rate, from the timestamps of its first frames (files don't always say,
     * and a wrong guess plays the clip too fast or too slow). Leaves the extractor at the start.
     */
    private static double measureFps(MediaExtractor ex) {
        long[] t = new long[61];
        int n = 0;
        while (n < t.length && ex.getSampleTime() >= 0) {
            t[n++] = ex.getSampleTime();
            ex.advance();
        }
        ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
        if (n < 8) return 0;
        java.util.Arrays.sort(t, 0, n);   // frames arrive in decoding order, not showing order
        long[] d = new long[n - 1];
        for (int i = 1; i < n; i++) d[i - 1] = t[i] - t[i - 1];
        java.util.Arrays.sort(d);
        long mid = d[d.length / 2];
        return mid > 0 ? 1e6 / mid : 0;
    }

    /** An H.264 frame no other frame refers to (nal_ref_idc 0), which can be skipped safely. */
    private static boolean disposable(MediaExtractor ex, ByteBuffer probe) {
        if ((ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) return false;
        probe.clear();
        int n;
        try { n = ex.readSampleData(probe, 0); } catch (Exception e) { return false; }
        if (n <= 0) return false;
        for (int i = 0; i + 4 < Math.min(n, 256); i++) {
            if (probe.get(i) == 0 && probe.get(i + 1) == 0 && probe.get(i + 2) == 1) {
                int h = probe.get(i + 3) & 0xFF, type = h & 0x1F;
                if (type == 1 || type == 5) return ((h >> 5) & 3) == 0;   // the first picture slice
                i += 3;
            }
        }
        return false;
    }

    /** The silent audio that drives the video clock: 20 ms blocks of zeros, timestamped. */
    private void tick() {
        ByteBuffer zero = ByteBuffer.allocateDirect(960 * 4);
        long ptsUs = 0;
        try {
            while (alive) {
                if (paused) { Thread.sleep(50); continue; }
                zero.clear();
                int w = audio.write(zero, zero.remaining(), AudioTrack.WRITE_BLOCKING, ptsUs * 1000);
                if (w < 0) break;
                ptsUs += 20_000;
            }
        } catch (Throwable ignored) { }
    }

    void pause() {
        paused = true;
        try { if (audio != null) audio.pause(); } catch (Throwable ignored) { }
    }

    void resume() {
        paused = false;
        try { if (audio != null) audio.play(); } catch (Throwable ignored) { }
    }

    void release() {
        alive = false;
        try { if (audio != null) audio.pause(); } catch (Throwable ignored) { }
        try { if (feeder != null) feeder.join(500); } catch (Throwable ignored) { }
        try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) { }
        try { if (ticker != null) ticker.interrupt(); } catch (Throwable ignored) { }
        try { if (audio != null) { audio.flush(); audio.release(); } } catch (Throwable ignored) { }
        codec = null;
        audio = null;
    }
}
