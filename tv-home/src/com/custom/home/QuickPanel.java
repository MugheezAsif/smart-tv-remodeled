package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Quick settings, laid out like the design mockup: a dark panel that slides in from the right
 * over whatever is on screen when the remote's settings button is pressed. At the top what is
 * playing, then a grid of tiles (OK changes or opens one), then volume and brightness as bars
 * (◀ ▶ move them).
 */
final class QuickPanel extends FrameLayout {

    static final int WIDTH_DP = 372;
    private static final int[] SLEEP = {0, 15, 30, 45, 60, 90, 120};
    private static final int PAD = 28, GAP = 9;

    private final TvService svc;
    private final AudioManager audio;
    private final View scrim;
    private final FrameLayout drawer;
    private final LinearLayout col;
    private final List<Tile> tiles = new ArrayList<>();
    private final List<Bar> bars = new ArrayList<>();
    private final boolean kids;
    private final NowPlaying np;
    private MediaCard media;
    private final TextView sub;

    /** dir: -1 left, 1 right, 0 OK. */
    interface StepAction { void run(int dir); }

    // ---------------------------------------------------------------- a tile in the grid

    private final class Tile extends LinearLayout {
        final TextView name, value;
        final GradientDrawable bg = new GradientDrawable();
        Runnable refresh;
        java.util.function.BooleanSupplier active = () -> false;

        Tile(Context c, String label, Runnable ok) {
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(14), 0, Ui.dp(12), 0);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(13));
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), 0x1FFFFFFF);
            setBackground(bg);
            name = new TextView(c);
            name.setText(label);
            Ui.text(name, 12, 600, Ui.INK);
            name.setSingleLine(true);
            value = new TextView(c);
            Ui.text(value, 10, 450, Ui.INK_MUTE);
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setPadding(0, Ui.dp(2), 0, 0);
            addView(name);
            addView(value);
            setOnFocusChangeListener((v, has) -> paint());
            setOnClickListener(v -> {
                Sounds.pop();
                if (ok != null) ok.run();
                updateAll();
            });
        }

        void update() {
            try {
                if (refresh != null) refresh.run();
            } catch (Throwable ignored) {
                // a value that can't be read just stays as it was
            }
            paint();
        }

        void paint() {
            boolean f = isFocused(), on = !f && active.getAsBoolean();
            bg.setColor(f ? 0xFFFFFFFF : on ? 0x38FFFFFF : 0x14FFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), f ? 0xFFFFFFFF : on ? 0x40FFFFFF : 0x1FFFFFFF);
            name.setTextColor(f ? 0xFF111111 : Ui.INK);
            value.setTextColor(f ? 0x99111111 : 0x99FFFFFF);
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    // ---------------------------------------------------------------- a full-width bar

    private final class Bar extends LinearLayout {
        final TextView name, value;
        final GradientDrawable bg = new GradientDrawable();
        final Widget.Draw track;
        final java.util.function.IntSupplier read;   // 0..100, or -1 for muted
        float shown = -1;

        Bar(Context c, String label, java.util.function.IntSupplier read, StepAction step) {
            super(c);
            this.read = read;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(13));
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), 0x1FFFFFFF);
            setBackground(bg);
            LinearLayout top = new LinearLayout(c);
            top.setOrientation(HORIZONTAL);
            name = new TextView(c);
            name.setText(label);
            Ui.text(name, 12, 600, Ui.INK);
            value = new TextView(c);
            Ui.text(value, 10, 500, Ui.INK_MUTE);
            top.addView(name, new LayoutParams(0, -2, 1f));
            top.addView(value);
            addView(top);
            track = new Widget.Draw(c, (cv, w, h, p) -> {
                boolean f = isFocused();
                float r = h / 2f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(f ? 0x26000000 : 0x26FFFFFF);
                cv.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
                float v = Math.max(0, shown) / 100f;
                p.setColor(f ? 0xFF111111 : 0xFFFFFFFF);
                if (v > 0) cv.drawRoundRect(new RectF(0, 0, Math.max(h, w * v), h), r, r, p);
            });
            LayoutParams tlp = new LayoutParams(-1, Ui.dp(4));
            tlp.topMargin = Ui.dp(9);
            addView(track, tlp);
            setOnFocusChangeListener((v, has) -> paint());
            setOnClickListener(v -> { step.run(0); updateAll(); });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    step.run(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    Sounds.tick();
                    update();
                    return true;
                }
                return false;
            });
        }

        void update() {
            int v;
            try { v = read.getAsInt(); } catch (Throwable e) { v = 0; }
            shown = v;
            value.setText(v < 0 ? "Muted" : v + " %");
            paint();
        }

        void paint() {
            boolean f = isFocused();
            bg.setColor(f ? 0xFFFFFFFF : 0x14FFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), f ? 0xFFFFFFFF : 0x1FFFFFFF);
            name.setTextColor(f ? 0xFF111111 : Ui.INK);
            value.setTextColor(f ? 0x99111111 : 0x99FFFFFF);
            track.invalidate();
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    // ---------------------------------------------------------------- what is playing

    private final class MediaCard extends LinearLayout {
        final ImageView art;
        final TextView title, line;
        final GradientDrawable bg = new GradientDrawable();

        MediaCard(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(14));
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), 0x1FFFFFFF);
            setBackground(bg);
            art = new ImageView(c);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setClipToOutline(true);
            GradientDrawable artBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFFF7A8A, 0xFF7B4DFF});
            artBg.setCornerRadius(Ui.dp(9));
            art.setBackground(artBg);
            addView(art, new LayoutParams(Ui.dp(42), Ui.dp(42)));
            LinearLayout t = new LinearLayout(c);
            t.setOrientation(VERTICAL);
            t.setPadding(Ui.dp(12), 0, 0, 0);
            title = new TextView(c);
            Ui.text(title, 12, 600, Ui.INK);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            line = new TextView(c);
            Ui.text(line, 10, 450, Ui.INK_MUTE);
            line.setSingleLine(true);
            line.setEllipsize(TextUtils.TruncateAt.END);
            line.setPadding(0, Ui.dp(2), 0, 0);
            t.addView(title);
            t.addView(line);
            addView(t, new LayoutParams(0, -2, 1f));
            setOnFocusChangeListener((v, has) -> paint());
            setOnClickListener(v -> { np.playPause(); postDelayed(this::update, 300); });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { np.next(); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) { np.previous(); return true; }
                return false;
            });
            update();
        }

        void update() {
            boolean has = np.hasMedia();
            setFocusable(has);
            if (has) {
                title.setText(np.title);
                String app = np.appLabel != null ? np.appLabel : "";
                line.setText(app + (app.isEmpty() ? "" : " · ") + (np.playing ? "OK to pause" : "OK to play") + " · ◀ ▶ skip");
                art.setImageBitmap(np.art);
            } else {
                title.setText("Nothing playing");
                line.setText(np.allowed() ? "Music and videos show here" : "Allow Home to see what's playing");
                art.setImageBitmap(null);
            }
            paint();
        }

        void paint() {
            boolean f = isFocused();
            bg.setColor(f ? 0xFFFFFFFF : 0x14FFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), f ? 0xFFFFFFFF : 0x1FFFFFFF);
            title.setTextColor(f ? 0xFF111111 : Ui.INK);
            line.setTextColor(f ? 0x99111111 : 0x99FFFFFF);
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    // ---------------------------------------------------------------- building

    QuickPanel(TvService svc) {
        super(svc);
        this.svc = svc;
        final Context c = svc;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        kids = Prefs.kidsNow(c);
        Sounds.configure(c);

        scrim = new View(c);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x00000000, 0x99000000}));
        addView(scrim, new LayoutParams(-1, -1));

        // A floating glass card, like the cards on Home. Over Home it is frosted wallpaper; over
        // an app or a film (where nothing behind can be blurred on this TV) a deep, see-through tint.
        drawer = new FrameLayout(c);
        final float radius = Ui.dp(24);
        drawer.setClipToOutline(true);
        drawer.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        if (HomeActivity.inFront) {
            drawer.addView(new GlassView(c, radius, GlassView.DARK), new LayoutParams(-1, -1));
            View dim = new View(c);
            dim.setBackgroundColor(0x66080A10);
            drawer.addView(dim, new LayoutParams(-1, -1));
        } else {
            drawer.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xD91E2230, 0xE60D0F16}));
        }
        View edge = new View(c);
        GradientDrawable eg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0, 0});
        eg.setCornerRadius(radius);
        eg.setColor(0);
        eg.setStroke(Math.max(1, Ui.dp(0.75f)), 0x40FFFFFF);
        edge.setBackground(eg);
        drawer.addView(edge, new LayoutParams(-1, -1));

        ScrollView scroll = new Glide.Vertical(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(26));   // also keeps a margin above and below the item in focus
        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(Ui.dp(PAD), Ui.dp(30), Ui.dp(PAD), Ui.dp(24));
        scroll.addView(col, new LayoutParams(-1, -2));
        drawer.addView(scroll, HomeActivity.inFront ? 2 : 0, new LayoutParams(-1, -1));

        // Heading, with the time, date and who is watching under it.
        TextView h = new TextView(c);
        h.setText("Quick settings");
        Ui.text(h, 19, 300, Ui.INK);
        h.setLetterSpacing(-0.01f);
        col.addView(h);
        sub = new TextView(c);
        Ui.text(sub, 10.5f, 450, 0x99FFFFFF);
        sub.setPadding(0, Ui.dp(3), 0, Ui.dp(16));
        col.addView(sub);

        np = new NowPlaying(c, () -> { if (media != null) media.update(); });
        media = new MediaCard(c);
        col.addView(media, new LinearLayout.LayoutParams(-1, Ui.dp(64)));

        // The grid.
        List<Tile> grid = new ArrayList<>();
        if (!kids) {
            Tile wifi = new Tile(c, "Wi‑Fi", () -> svc.openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS));
            wifi.refresh = () -> wifi.value.setText(network(c));
            wifi.active = () -> !network(c).equals("Not connected");
            grid.add(wifi);

            Tile bt = new Tile(c, "Bluetooth", null);
            bt.refresh = () -> bt.value.setText(bluetooth(c) + "  ·  hold OK to pair");
            bt.active = () -> !bluetooth(c).equals("Off");
            bt.setOnClickListener(v -> {
                Sounds.pop();
                android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                if (a == null) return;
                try {
                    if (a.isEnabled()) a.disable(); else a.enable();
                } catch (SecurityException ignored) { }
                bt.value.setText(a.isEnabled() ? "Turning off…" : "Turning on…");
                postDelayed(bt::update, 1500);
                postDelayed(bt::update, 4000);
            });
            bt.setOnLongClickListener(v -> { svc.openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS); return true; });
            grid.add(bt);
        }

        if (!kids) {
            // The TV's built-in receivers: Apple AirPlay (Mac, iPhone, iPad) and Miracast
            // (Windows, Android). OK: how to connect, or the switch if AirPlay is off.
            // Hold OK: Miracast's own "waiting for a device" screen.
            Tile share = new Tile(c, "Screen share", null);
            share.refresh = () -> {
                ScreenShare.check(c, share::update);
                share.value.setText(ScreenShare.airplayOn == null ? "Checking…"
                        : ScreenShare.airplayOn ? "AirPlay on  ·  hold OK for Windows"
                        : "AirPlay is off  ·  OK to turn on");
            };
            share.active = () -> Boolean.TRUE.equals(ScreenShare.airplayOn);
            share.setOnClickListener(v -> {
                Sounds.pop();
                if (Boolean.TRUE.equals(ScreenShare.airplayOn)) {
                    share.value.setText("On a Mac: Control Centre › Screen Mirroring › " + ScreenShare.tvName(c));
                } else {
                    svc.openTvSettings();
                    ScreenShare.say(c, "Turn on AirPlay: System › AirPlay and HomeKit Settings › Apple AirPlay and HomeKit");
                }
            });
            share.setOnLongClickListener(v -> { svc.closePanel(); ScreenShare.openMiracast(c); return true; });
            grid.add(share);
        }

        Tile eye = new Tile(c, "Eye comfort", () -> Prefs.step(c, Prefs.EYE, 1));
        eye.refresh = () -> eye.value.setText(Prefs.label(c, Prefs.EYE)
                + (Prefs.is(c, Prefs.EYE, "sunset") ? (TvService.eyeOnNow(c) ? " · on now" : " · off now") : ""));
        eye.active = () -> TvService.eyeOnNow(c);
        grid.add(eye);

        Tile warm = new Tile(c, "Warmth", () -> {
            String[] order = {"low", "medium", "high"};
            String v = Prefs.get(c, Prefs.EYE_WARMTH);
            int i = v.equals("low") ? 0 : v.equals("high") ? 2 : 1;
            Prefs.set(c, Prefs.EYE_WARMTH, order[(i + 1) % 3]);
        });
        warm.refresh = () -> warm.value.setText(Prefs.label(c, Prefs.EYE_WARMTH));
        grid.add(warm);

        Tile sleep = new Tile(c, "Sleep timer", () -> {
            int cur = svc.sleepMinutes(), i = 0;
            for (int k = 0; k < SLEEP.length; k++) if (SLEEP[k] == cur) i = k;
            svc.setSleep(SLEEP[(i + 1) % SLEEP.length]);
        });
        sleep.refresh = () -> {
            int left = svc.sleepLeft();
            sleep.value.setText(left == 0 ? "Off" : left + " min left");
        };
        sleep.active = () -> svc.sleepLeft() > 0;
        grid.add(sleep);

        Tile who = new Tile(c, "Who's watching", () -> svc.openInHome("who"));
        who.refresh = () -> who.value.setText(Prefs.current(c).name);
        grid.add(who);

        if (!kids) {
            Tile inputs = new Tile(c, "Inputs", () -> svc.openInHome("inputs"));
            inputs.value.setText("HDMI, TV");
            grid.add(inputs);
            Tile custom = new Tile(c, "Customise", () -> svc.openInHome("customise"));
            custom.value.setText("Wallpaper, clock, dock");
            grid.add(custom);
            Tile tv = new Tile(c, "TV settings", svc::openTvSettings);
            tv.value.setText("Picture, sound, more");
            grid.add(tv);
        }
        Tile off = new Tile(c, "Turn off", () -> {
            svc.closePanel();
            svc.goToSleep();
        });
        off.value.setText("Standby");
        grid.add(off);

        LinearLayout row = null;
        for (int i = 0; i < grid.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Ui.dp(54));
                rlp.topMargin = Ui.dp(GAP);
                col.addView(row, rlp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i % 2 == 1) lp.leftMargin = Ui.dp(GAP);
            row.addView(grid.get(i), lp);
            tiles.add(grid.get(i));
        }
        if (grid.size() % 2 == 1) row.addView(new View(c), new LinearLayout.LayoutParams(0, -1, 1f));

        // Volume and brightness bars.
        addBar(new Bar(c, "Volume", () -> {
            if (audio == null) return 0;
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) return -1;
            int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            return Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
        }, dir -> {
            if (audio == null) return;
            if (dir == 0) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
            else audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        }), 14);
        addBar(new Bar(c, "Brightness", () -> brightness(c), dir -> {
            int now = brightness(c);
            if (dir != 0) setBrightness(c, Math.max(10, Math.min(100, now + dir * 10)));
        }), GAP);

        TextView keys = new TextView(c);
        keys.setText("OK to change  ·  ◀ ▶ on the bars  ·  Back to close");
        Ui.text(keys, 9.6f, 450, 0x73FFFFFF);
        keys.setPadding(0, Ui.dp(14), 0, 0);
        col.addView(keys);

        LayoutParams dlp = new LayoutParams(Ui.dp(WIDTH_DP), -1, Gravity.END);
        dlp.setMargins(0, Ui.dp(16), Ui.dp(16), Ui.dp(16));
        addView(drawer, dlp);
    }

    private void addBar(Bar b, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(58));
        lp.topMargin = Ui.dp(topDp);
        col.addView(b, lp);
        bars.add(b);
    }

    private void updateAll() {
        paintSub();
        media.update();
        for (Tile t : tiles) t.update();
        for (Bar b : bars) b.update();
    }

    private void paintSub() {
        Context c = getContext();
        Prefs.Profile who = Prefs.current(c);
        long left = Prefs.leftMs(c, who);
        String time = DateFormat.getTimeFormat(c).format(new Date());
        String date = DateFormat.format("EEEE d MMMM", new Date()).toString();
        sub.setText(time + "  ·  " + date + "  ·  " + who.name + (who.kids ? " (kids)" : "")
                + (left >= 0 ? "  ·  " + Prefs.leftText(left) : ""));
    }

    // ---------------------------------------------------------------- brightness, Wi‑Fi, Bluetooth

    /**
     * The panel's backlight (0–100), through TCL's own picture library (com.tcl.tv.display):
     * Android's brightness setting doesn't reach the backlight on this TV. Falls back to
     * Android's setting on a TV without that library.
     */
    private static Object backlight;

    private static Object backlightManager() {
        if (backlight == null) {
            try {
                Class<?> k = Class.forName("com.tcl.tv.pq.tvsdk.TvBacklightManagerImpl");
                backlight = k.getMethod("getInstance").invoke(null);
            } catch (Throwable e) {
                backlight = Boolean.FALSE;   // not a TCL TV, or no access
            }
        }
        return backlight == Boolean.FALSE ? null : backlight;
    }

    static int brightness(Context c) {
        Object m = backlightManager();
        if (m != null) {
            try {
                return Math.max(0, Math.min(100, (Integer) m.getClass().getMethod("getBacklight").invoke(m)));
            } catch (Throwable ignored) { }
        }
        int v = android.provider.Settings.System.getInt(c.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
        return Math.max(0, Math.min(100, Math.round(v * 100f / 255f / 10f) * 10));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void setBrightness(Context c, int percent) {
        Object m = backlightManager();
        if (m != null) {
            try {
                Class apply = Class.forName("com.tcl.tv.pq.EnApplyType");
                Class act = Class.forName("com.tcl.tv.pq.EnTclActType");
                m.getClass().getMethod("setBacklight", apply, int.class, act)
                        .invoke(m, Enum.valueOf(apply, "EN_APPLY_CURRENT"), percent, Enum.valueOf(act, "EN_TCL_ACT_EXEC_SAVE"));
                return;
            } catch (Throwable e) {
                android.util.Log.w("QuickPanel", "TCL backlight", e);
            }
        }
        if (!android.provider.Settings.System.canWrite(c)) {
            android.widget.Toast.makeText(c, "Brightness needs permission to change settings", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        android.provider.Settings.System.putInt(c.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        android.provider.Settings.System.putInt(c.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, Math.round(percent * 255f / 100f));
    }

    static String network(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null) return "Not connected";
            if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) return "Cable";
            return nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "Connected" : "No internet";
        } catch (Throwable e) {
            return "—";
        }
    }

    static String bluetooth(Context c) {
        android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
        if (a == null) return "—";
        try {
            if (!a.isEnabled()) return "Off";
            for (android.bluetooth.BluetoothDevice d : a.getBondedDevices()) {
                try {
                    java.lang.reflect.Method m = d.getClass().getMethod("isConnected");
                    if (Boolean.TRUE.equals(m.invoke(d))) {
                        String n = d.getName();
                        if (n != null && !n.isEmpty()) return n.length() > 16 ? n.substring(0, 15) + "…" : n;
                    }
                } catch (Throwable ignored) { }
            }
            return "On";
        } catch (SecurityException e) {
            return "On";
        }
    }

    // ---------------------------------------------------------------- in and out

    void enter() {
        np.start();
        updateAll();
        // Android's own click would play over ours on every tile: silence it when ours is on.
        silence(drawer, !Sounds.on);
        getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (was != null && now != null) Sounds.tick();
        });
        scrim.setAlpha(0f);
        drawer.setTranslationX(Ui.dp(WIDTH_DP + 16));
        // Slide in once the window's first (heaviest) frame is on screen, so the slide itself
        // never has to share a frame with setting the window up.
        final boolean[] started = {false};
        Runnable slide = () -> {
            if (started[0]) return;
            started[0] = true;
            scrim.animate().alpha(1f).setDuration(260).start();
            drawer.animate().translationX(0).setDuration(360).setInterpolator(Page.EASE).start();
        };
        getViewTreeObserver().registerFrameCommitCallback(() -> post(slide));
        postDelayed(slide, 250);   // in case the first frame is never reported
        View first = media.isFocusable() ? media : (tiles.isEmpty() ? null : tiles.get(0));
        if (first != null) first.requestFocus();
        // Keep the sleep timer, clock and playing item current while the panel is open.
        postDelayed(new Runnable() {
            @Override public void run() {
                if (!isAttachedToWindow()) return;
                updateAll();
                postDelayed(this, 15_000);
            }
        }, 15_000);
    }

    private static void silence(View v, boolean enabled) {
        v.setSoundEffectsEnabled(enabled);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) silence(g.getChildAt(i), enabled);
        }
    }

    void exit(Runnable done) {
        np.stop();
        scrim.animate().alpha(0f).setDuration(200).start();
        drawer.animate().translationX(Ui.dp(WIDTH_DP + 16)).setDuration(220).setInterpolator(Page.EASE)
                .withEndAction(done).start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        np.stop();
    }

    /** A white rounded button used on full-screen messages. */
    static TextView pill(Context c, String label) {
        final TextView b = new TextView(c);
        b.setText(label);
        Ui.text(b, 14, 600, Ui.INK);
        b.setPadding(Ui.dp(20), Ui.dp(10), Ui.dp(20), Ui.dp(10));
        b.setFocusable(true);
        b.setClickable(true);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(22));
        bg.setColor(0x26FFFFFF);
        b.setBackground(bg);
        b.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xFFFFFFFF : 0x26FFFFFF);
            b.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
            b.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(200).setInterpolator(Page.EASE).start();
        });
        return b;
    }
}
