package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The quick panel: slides in from the right over whatever is playing when you press the
 * remote's settings button. ◀ ▶ change a value, OK steps through it or opens the item.
 */
final class QuickPanel extends FrameLayout {

    static final int WIDTH_DP = 300;
    private static final int[] SLEEP = {0, 15, 30, 45, 60, 90, 120};

    private final TvService svc;
    private final AudioManager audio;
    private final View scrim;
    private final LinearLayout drawer, list;
    private final List<Row> rows = new ArrayList<>();
    private final boolean kids;

    /** One line: a name on the left, its value on the right. */
    private final class Row extends LinearLayout {
        final TextView name, value;
        final GradientDrawable bg = new GradientDrawable();
        final Runnable refresh;
        final StepAction step;

        Row(Context c, String label, Runnable refresh, StepAction step) {
            super(c);
            this.refresh = refresh;
            this.step = step;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(12));
            bg.setColor(0xFFFFFFFF);
            bg.setAlpha(0);
            setBackground(bg);
            name = new TextView(getContext());
            name.setText(label);
            Ui.text(name, 13, 500, Ui.INK);
            value = new TextView(getContext());
            Ui.text(value, 12, 500, Ui.INK_MUTE);
            value.setGravity(Gravity.END);
            addView(name, new LayoutParams(0, -2, 1f));
            addView(value, new LayoutParams(-2, -2));
            setOnFocusChangeListener((v, has) -> paint(has));
            setOnClickListener(v -> { step.run(0); update(); });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    step.run(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    update();
                    return true;
                }
                return false;
            });
        }

        void paint(boolean has) {
            bg.setAlpha(has ? 255 : 0);
            name.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
            value.setTextColor(has ? 0xB30B0D12 : Ui.INK_MUTE);
        }

        void update() {
            try {
                if (refresh != null) refresh.run();
            } catch (Throwable ignored) {
                // a value that can't be read just stays as it was
            }
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** dir: -1 left, 1 right, 0 OK. */
    interface StepAction { void run(int dir); }

    QuickPanel(TvService svc) {
        super(svc);
        this.svc = svc;
        audio = (AudioManager) svc.getSystemService(Context.AUDIO_SERVICE);
        kids = Prefs.kidsNow(svc);
        Context c = svc;

        scrim = new View(c);
        scrim.setBackground(new android.graphics.drawable.GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00000000, 0x80000000}));
        addView(scrim, new LayoutParams(-1, -1));

        drawer = new LinearLayout(c);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(Ui.dp(14), Ui.dp(30), Ui.dp(14), Ui.dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF12151D);
        float r = Ui.dp(26);
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        drawer.setBackground(bg);

        // Header: time, date, who is watching.
        TextClock clock = new TextClock(c);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        Ui.text(clock, 34, 250, Ui.INK);
        clock.setPadding(Ui.dp(14), 0, 0, 0);
        drawer.addView(clock);
        TextClock date = new TextClock(c);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        Ui.text(date, 12, 500, Ui.INK_MUTE);
        date.setPadding(Ui.dp(15), Ui.dp(4), 0, 0);
        drawer.addView(date);
        Prefs.Profile who = Prefs.current(c);
        TextView person = new TextView(c);
        long left = Prefs.leftMs(c, who);
        person.setText(who.name + (who.kids ? "  ·  Kids" : "") + (left >= 0 ? "  ·  " + Prefs.leftText(left) : ""));
        Ui.text(person, 12, 600, who.color);
        person.setPadding(Ui.dp(15), Ui.dp(4), 0, Ui.dp(14));
        drawer.addView(person);

        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        // The rows scroll when they don't all fit; focus moving down brings the next one into view.
        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(list, new LayoutParams(-1, -2));
        drawer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Volume: ◀ ▶ quieter / louder, OK mutes.
        final Row[] vol = new Row[1];
        vol[0] = add("Volume", () -> {
            if (audio == null) { vol[0].value.setText("—"); return; }
            boolean muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
            vol[0].value.setText(muted ? "Muted" : String.valueOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)));
        }, dir -> {
            if (audio == null) return;
            if (dir == 0) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
            else audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        });

        // Brightness: ◀ ▶ dimmer / brighter, in tenths.
        final Row[] bright = new Row[1];
        bright[0] = add("Brightness", () -> bright[0].value.setText(brightness(c) + " %"), dir -> {
            int now = brightness(c);
            int next = dir == 0 ? (now >= 100 ? 10 : Math.min(100, now + 10)) : Math.max(10, Math.min(100, now + dir * 10));
            setBrightness(c, next);
        });

        // Wi‑Fi: what it is connected to; OK opens the TV's own network settings (apps can't
        // switch Wi‑Fi on and off themselves any more).
        final Row[] wifi = new Row[1];
        wifi[0] = add("Wi‑Fi", () -> wifi[0].value.setText(network(c)), dir -> {
            if (dir == 0) svc.openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS);
        });

        // Bluetooth: ◀ ▶ off / on, OK opens pairing in the TV's settings.
        final Row[] bt = new Row[1];
        bt[0] = add("Bluetooth", () -> bt[0].value.setText(bluetooth(c)), dir -> {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (dir == 0 || a == null) { svc.openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS); return; }
            try {
                if (dir > 0 && !a.isEnabled()) a.enable();
                else if (dir < 0 && a.isEnabled()) a.disable();
            } catch (SecurityException ignored) { }
            // The radio takes a moment to change; show the result when it has.
            postDelayed(() -> bt[0].update(), 1500);
            postDelayed(() -> bt[0].update(), 4000);
        });

        final Row[] eye = new Row[1];
        eye[0] = add("Eye comfort", () -> eye[0].value.setText(Prefs.label(c, Prefs.EYE)
                + (Prefs.is(c, Prefs.EYE, "sunset") ? (TvService.eyeOnNow(c) ? " (on)" : " (off now)") : "")),
                dir -> Prefs.step(c, Prefs.EYE, dir < 0 ? -1 : 1));
        final Row[] warm = new Row[1];
        warm[0] = add("Warmth", () -> warm[0].value.setText(Prefs.label(c, Prefs.EYE_WARMTH)), dir -> {
            String[] order = {"low", "medium", "high"};
            String v = Prefs.get(c, Prefs.EYE_WARMTH);
            int i = v.equals("low") ? 0 : v.equals("high") ? 2 : 1;
            i = dir == 0 ? (i + 1) % 3 : Math.max(0, Math.min(2, i + dir));
            Prefs.set(c, Prefs.EYE_WARMTH, order[i]);
        });

        final Row[] sleep = new Row[1];
        sleep[0] = add("Sleep timer", () -> {
            int left2 = svc.sleepLeft();
            sleep[0].value.setText(left2 == 0 ? "Off" : left2 + " min");
        }, dir -> {
            int cur = svc.sleepMinutes(), i = 0;
            for (int k = 0; k < SLEEP.length; k++) if (SLEEP[k] == cur) i = k;
            i = dir < 0 ? Math.max(0, i - 1) : (dir == 0 ? (i + 1) % SLEEP.length : Math.min(SLEEP.length - 1, i + 1));
            svc.setSleep(SLEEP[i]);
        });

        final Row[] whoRow = new Row[1];
        whoRow[0] = add("Who's watching", () -> whoRow[0].value.setText(Prefs.current(c).name), dir -> {
            if (dir == 0) svc.openInHome("who");
        });
        if (!kids) {
            add("Inputs", null, dir -> { if (dir == 0) svc.openInHome("inputs"); }).value.setText("HDMI, TV");
            add("Customise Home", null, dir -> { if (dir == 0) svc.openInHome("customise"); });
            add("All TV settings", null, dir -> { if (dir == 0) svc.openTvSettings(); });
        }
        add("Turn off TV", null, dir -> {
            if (dir == 0) {
                svc.closePanel();
                svc.goToSleep();
            }
        });

        addView(drawer, new LayoutParams(Ui.dp(WIDTH_DP), -1, Gravity.END));
    }

    // ---------------------------------------------------------------- brightness, Wi‑Fi, Bluetooth

    /** Screen brightness as a percentage of the system's 0–255 scale. */
    static int brightness(Context c) {
        int v = android.provider.Settings.System.getInt(c.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
        return Math.max(0, Math.min(100, Math.round(v * 100f / 255f / 10f) * 10));
    }

    static void setBrightness(Context c, int percent) {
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

    private Row add(String label, Runnable refresh, StepAction step) {
        Row row = new Row(getContext(), label, refresh, step != null ? step : d -> { });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(40));
        lp.topMargin = rows.isEmpty() ? 0 : Ui.dp(2);
        list.addView(row, lp);
        rows.add(row);
        final int i = rows.size() - 1;
        row.setOnKeyListener(chain(row, i));
        return row;
    }

    /** Up on the first row and Down on the last stay put; the other keys behave as the row says. */
    private View.OnKeyListener chain(final Row row, final int index) {
        return (v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_UP && index == 0) return true;
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && index == rows.size() - 1) return true;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                row.step.run(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                for (Row r2 : rows) r2.update();
                return true;
            }
            return false;
        };
    }

    void enter() {
        for (Row r : rows) r.update();
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(260).start();
        drawer.setTranslationX(Ui.dp(WIDTH_DP));
        drawer.animate().translationX(0).setDuration(360).setInterpolator(Page.EASE).start();
        if (!rows.isEmpty()) rows.get(0).requestFocus();
        // Keep the sleep timer's minutes current while the panel is open.
        postDelayed(new Runnable() {
            @Override public void run() {
                for (Row r : rows) r.update();
                if (isAttachedToWindow()) postDelayed(this, 15_000);
            }
        }, 15_000);
    }

    void exit(Runnable done) {
        scrim.animate().alpha(0f).setDuration(200).start();
        drawer.animate().translationX(Ui.dp(WIDTH_DP)).setDuration(220).setInterpolator(Page.EASE)
                .withEndAction(done).start();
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
