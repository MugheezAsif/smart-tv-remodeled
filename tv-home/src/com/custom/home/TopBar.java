package com.custom.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The bar across the top: Home, Apps, Inputs, Art and Settings in a glass pill on the left;
 * Wi-Fi, headphones and the current person on the right. Sizes follow the design mockup
 * (1 % of the screen width = 9.6 dp).
 *
 * The page on screen has a white pill. Up from the top of any page moves into the bar, Down
 * goes back, OK opens the page.
 */
public class TopBar extends FrameLayout {

    // Every place Home can be. Search opens Apps; Widgets and Phone open from Settings.
    static final int SEARCH = 0, HOME = 1, APPS = 2, INPUTS = 3, ART = 4, WIDGETS = 5, PHONE = 6, SETTINGS = 7;
    private static final String[] LABELS = {"Home", "Apps", "Inputs", "Art", "Settings"};
    private static final int[] ITEMS = {HOME, APPS, INPUTS, ART, SETTINGS};

    interface Host {
        void onMenuSelect(int item);
        /** Down out of the bar: put focus back on the current page. */
        void onMenuExit();
        /** Down from the profile picture: the widgets on Home, otherwise the same as onMenuExit. */
        default void onMenuExitRight() { onMenuExit(); }
        /** OK on the person at the right. */
        void onAvatar();
    }

    private final Host host;
    private final List<Pill> pills = new ArrayList<>();
    private final TextView wifi, phones;
    private final Avatar avatar;
    private int current = HOME;

    private final class Pill extends TextView {
        final GradientDrawable bg = new GradientDrawable();
        final int item;

        Pill(Context c, int index) {
            super(c);
            item = ITEMS[index];
            setText(LABELS[index]);
            Ui.text(this, 11, 450, 0xCCFFFFFF);
            setGravity(Gravity.CENTER);
            setPadding(Ui.dp(14.4f), Ui.dp(5.3f), Ui.dp(14.4f), Ui.dp(5.3f));
            bg.setCornerRadius(Ui.dp(99));
            bg.setColor(0xFFFFFFFF);
            bg.setAlpha(0);
            setBackground(bg);
            setFocusable(true);
            setClickable(true);
            setOnClickListener(v -> host.onMenuSelect(item));
            setOnFocusChangeListener((v, has) -> {
                for (Pill p : pills) p.paint();
                animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(has ? 220 : 160)
                        .setInterpolator(Page.EASE).start();
            });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                int i = pills.indexOf(this);
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_DOWN: host.onMenuExit(); return true;
                    case KeyEvent.KEYCODE_DPAD_UP: return true;
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        if (i > 0) pills.get(i - 1).requestFocus();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        if (i < pills.size() - 1) pills.get(i + 1).requestFocus();
                        else avatar.requestFocus();
                        return true;
                }
                return false;
            });
        }

        /** White when focused, or when it is the page on screen and the bar isn't in use. */
        void paint() {
            boolean barFocused = isOpen();
            boolean on = isFocused() || (!barFocused && item == current);
            boolean here = barFocused && item == current && !isFocused();
            bg.setAlpha(on ? 255 : here ? 46 : 0);
            setTextColor(on ? 0xFF111111 : here ? 0xFFFFFFFF : 0xCCFFFFFF);
            setTypeface(Ui.inter(getContext(), on || here ? 550 : 450, false));
        }
    }

    /** The current person's initial on a warm gradient. */
    private final class Avatar extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        String letter = "M";
        int[] colors = {0xFFFFB38A, 0xFFE86A8A};

        Avatar(Context c) {
            super(c);
            setFocusable(true);
            setClickable(true);
            text.setTypeface(Ui.inter(c, 600, false));
            text.setTextSize(Ui.dp(10.6f) * Ui.textScale);
            text.setColor(0xFF1B1020);
            text.setTextAlign(Paint.Align.CENTER);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(2));
            ring.setColor(0xFFFFFFFF);
            setOnClickListener(v -> host.onAvatar());
            setOnFocusChangeListener((v, has) -> {
                for (Pill pl : pills) pl.paint();
                invalidate();
                animate().scaleX(has ? 1.12f : 1f).scaleY(has ? 1.12f : 1f).setDuration(200).setInterpolator(Page.EASE).start();
            });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) { pills.get(pills.size() - 1).requestFocus(); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) { host.onMenuExitRight(); return true; }
                return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_RIGHT;
            });
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = Math.min(getWidth(), getHeight()) / 2f;
            p.setShader(new LinearGradient(0, 0, getWidth(), getHeight(), colors[0], colors[1], Shader.TileMode.CLAMP));
            c.drawCircle(getWidth() / 2f, getHeight() / 2f, r - Ui.dp(1), p);
            if (isFocused()) c.drawCircle(getWidth() / 2f, getHeight() / 2f, r - Ui.dp(1), ring);
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(letter, getWidth() / 2f, getHeight() / 2f - (fm.ascent + fm.descent) / 2f, text);
        }
    }

    public TopBar(Context c, Host host) {
        super(c);
        this.host = host;
        setClipChildren(false);
        setClipToPadding(false);
        setPadding(Ui.dp(48), Ui.dp(34.6f), Ui.dp(48), 0);

        // Left: the pages, in one glass pill.
        FrameLayout pillBox = new FrameLayout(c);
        pillBox.setClipChildren(false);
        pillBox.setClipToPadding(false);
        // White at 12 % with a faint edge, like the mockup's glass pill (no blur needed this small).
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(Ui.dp(99));
        box.setColor(0x26FFFFFF);
        box.setStroke(Math.max(1, Ui.dp(0.6f)), 0x40FFFFFF);
        pillBox.setBackground(box);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(Ui.dp(3.8f), Ui.dp(3.8f), Ui.dp(3.8f), Ui.dp(3.8f));
        for (int i = 0; i < LABELS.length; i++) {
            Pill p = new Pill(c, i);
            pills.add(p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.leftMargin = Ui.dp(3.8f);
            row.addView(p, lp);
        }
        // Liquid glass: a real lens behind the pages (draws nothing in the other glass styles).
        pillBox.addView(new GlassView(c, Ui.dp(99), GlassView.LIGHT, true), new LayoutParams(-1, -1));
        pillBox.addView(row, new LayoutParams(-2, -2));
        addView(pillBox, new LayoutParams(-2, -2, Gravity.TOP | Gravity.START));

        // Right: status chips and the person.
        LinearLayout status = new LinearLayout(c);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setClipChildren(false);
        status.setClipToPadding(false);
        wifi = chip(c, "Wi‑Fi");
        phones = chip(c, "Headphones");
        status.addView(wifi);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.leftMargin = Ui.dp(9.6f);
        status.addView(phones, plp);
        avatar = new Avatar(c);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(25), Ui.dp(25));
        alp.leftMargin = Ui.dp(9.6f);
        status.addView(avatar, alp);
        int barH = Ui.dp(3.8f * 2 + 5.3f * 2) + Math.round(Ui.dp(11) * Ui.textScale * 1.22f);
        LayoutParams slp = new LayoutParams(-2, barH, Gravity.TOP | Gravity.END);
        addView(status, slp);

        for (Pill p : pills) p.paint();
        refreshStatus();
    }

    private static TextView chip(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s);
        Ui.text(t, 11, 450, 0xDDFFFFFF);
        t.setPadding(Ui.dp(4), Ui.dp(4.3f), Ui.dp(4), Ui.dp(4.3f));
        if (Ui.textShadow) t.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x80000000);
        return t;
    }

    /** Wi-Fi shows when the TV is on Wi-Fi (or a cable); Headphones only when some are connected. */
    void refreshStatus() {
        Context c = getContext();
        boolean online = false, wired = false;
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            online = nc != null;
            wired = nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        } catch (Throwable ignored) { }
        wifi.setText(!online ? "Offline" : wired ? "Ethernet" : "Wi‑Fi");
        wifi.setAlpha(online ? 1f : 0.6f);
        boolean heads = false;
        try {
            AudioManager am = c.getSystemService(AudioManager.class);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == 26 /* BLE headset */) heads = true;
            }
        } catch (Throwable ignored) { }
        phones.setVisibility(heads ? VISIBLE : GONE);
    }

    /** The person at the right: their initial and avatar colours. */
    void setPerson(String name, int from, int to) {
        avatar.letter = name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
        avatar.colors = new int[]{from, to};
        avatar.invalidate();
    }

    /** Kept for the old menu's callers: nothing to dim with a top bar. */
    void pageOpening() { }

    /** True while one of the bar's buttons has focus. */
    boolean isOpen() {
        for (Pill p : pills) if (p.isFocused()) return true;
        return avatar.isFocused();
    }

    void setCurrent(int item) {
        if (item == SEARCH) item = APPS;
        if (item == WIDGETS || item == PHONE) item = SETTINGS;
        if (item == ART) item = HOME;
        current = item;
        for (Pill p : pills) p.paint();
    }

    int current() { return current; }

    /** The button of the page on screen. */
    View currentButton() {
        for (Pill p : pills) if (p.item == current) return p;
        return pills.get(0);
    }

    /** Move focus into the bar, on the current page's button. */
    void enter() {
        for (Pill p : pills) if (p.item == current) { p.requestFocus(); return; }
        pills.get(0).requestFocus();
    }

    /** Fade the bar away (full-screen settings) or back. */
    void setShown(boolean on) {
        setDescendantFocusability(on ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        animate().alpha(on ? 1f : 0f).translationY(on ? 0 : -Ui.dp(8)).setDuration(on ? 320 : 200)
                .setInterpolator(Page.EASE).start();
    }
}
