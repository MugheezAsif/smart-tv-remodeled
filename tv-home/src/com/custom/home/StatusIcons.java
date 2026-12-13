package com.custom.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The capsule at the top right: Wi-Fi strength (or cable, or offline) and where the sound is
 * going (TV speakers, a soundbar on HDMI ARC, Bluetooth, headphones), drawn as icons.
 */
final class StatusIcons extends LinearLayout {
    static final int NET_OFF = 0, NET_WIFI = 1, NET_CABLE = 2;
    static final int OUT_TV = 0, OUT_BAR = 1, OUT_BT = 2, OUT_PHONES = 3, OUT_USB = 4;

    private int net = NET_WIFI, bars = 4, out = OUT_TV;
    private final Widget.Draw netIcon, outIcon;
    private final TextView outLabel;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final AudioDeviceCallback audioCb = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { refresh(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { refresh(); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); postDelayed(this, 20_000); }
    };

    StatusIcons(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.dp(10), 0, Ui.dp(11), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(99));
        bg.setColor(0x2E000000);
        bg.setStroke(Math.max(1, Ui.dp(0.6f)), 0x2EFFFFFF);
        setBackground(bg);
        netIcon = new Widget.Draw(c, (cv, w, h, q) -> drawNet(cv, w, h));
        addView(netIcon, new LayoutParams(Ui.dp(15), Ui.dp(15)));
        android.view.View sep = new android.view.View(c);
        sep.setBackgroundColor(0x33FFFFFF);
        LayoutParams slp = new LayoutParams(Math.max(1, Ui.dp(0.6f)), Ui.dp(11));
        slp.leftMargin = Ui.dp(9);
        slp.rightMargin = Ui.dp(9);
        addView(sep, slp);
        outIcon = new Widget.Draw(c, (cv, w, h, q) -> drawOut(cv, w, h));
        addView(outIcon, new LayoutParams(Ui.dp(15), Ui.dp(15)));
        outLabel = new TextView(c);
        Ui.text(outLabel, 10.5f, 500, 0xE6FFFFFF);
        outLabel.setSingleLine(true);
        outLabel.setMaxWidth(Ui.dp(120));
        outLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LayoutParams llp = new LayoutParams(-2, -2);
        llp.leftMargin = Ui.dp(6);
        addView(outLabel, llp);
        refresh();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try { getContext().getSystemService(AudioManager.class).registerAudioDeviceCallback(audioCb, null); } catch (Throwable ignored) { }
        removeCallbacks(tick);
        post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        try { getContext().getSystemService(AudioManager.class).unregisterAudioDeviceCallback(audioCb); } catch (Throwable ignored) { }
        removeCallbacks(tick);
    }

    void refresh() {
        Context c = getContext();
        int n = NET_OFF, b = 0;
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null) {
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) n = NET_CABLE;
                else {
                    n = NET_WIFI;
                    WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
                    @SuppressWarnings("deprecation") int rssi = wm.getConnectionInfo().getRssi();
                    b = rssi >= -55 ? 4 : rssi >= -65 ? 3 : rssi >= -75 ? 2 : 1;
                }
            }
        } catch (Throwable ignored) { n = NET_WIFI; b = 3; }
        int o = OUT_TV;
        String name = "TV speakers";
        try {
            AudioManager am = c.getSystemService(AudioManager.class);
            int best = 0;   // the most specific device wins: Bluetooth, then headphones, then soundbar
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType(), rank = 0, kind = OUT_TV;
                String nm = null;
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 || t == 27) {
                    rank = 4; kind = OUT_BT;
                    nm = d.getProductName() == null ? "Bluetooth" : d.getProductName().toString();
                } else if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                    rank = 3; kind = OUT_PHONES; nm = "Headphones";
                } else if (t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE) {
                    rank = 2; kind = OUT_USB; nm = "USB audio";
                } else if (t == AudioDeviceInfo.TYPE_HDMI_ARC || t == 29 /* eARC */) {
                    rank = 1; kind = OUT_BAR; nm = "Soundbar";
                }
                if (rank > best) { best = rank; o = kind; name = nm; }
            }
        } catch (Throwable ignored) { }
        boolean changed = n != net || b != bars || o != out || !name.contentEquals(outLabel.getText());
        net = n; bars = b; out = o;
        outLabel.setText(name);
        if (changed) { netIcon.invalidate(); outIcon.invalidate(); }
    }

    // ---------------------------------------------------------------- icons

    private void drawNet(Canvas cv, int w, int h) {
        float s = Math.min(w, h), cx = w / 2f, by = h * 0.86f;
        p.setStrokeCap(Paint.Cap.ROUND);
        if (net == NET_CABLE) {
            // Three linked ports, like a network diagram.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            float q = s * 0.22f;
            RectF r = new RectF(cx - q / 2, h * 0.1f, cx + q / 2, h * 0.1f + q);
            cv.drawRoundRect(r, q * 0.2f, q * 0.2f, p);
            r.set(w * 0.12f, h * 0.68f, w * 0.12f + q, h * 0.68f + q);
            cv.drawRoundRect(r, q * 0.2f, q * 0.2f, p);
            r.set(w * 0.88f - q, h * 0.68f, w * 0.88f, h * 0.68f + q);
            cv.drawRoundRect(r, q * 0.2f, q * 0.2f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.09f);
            cv.drawLine(cx, h * 0.1f + q, cx, h * 0.5f, p);
            cv.drawLine(w * 0.12f + q / 2, h * 0.5f, w * 0.88f - q / 2, h * 0.5f, p);
            cv.drawLine(w * 0.12f + q / 2, h * 0.5f, w * 0.12f + q / 2, h * 0.68f, p);
            cv.drawLine(w * 0.88f - q / 2, h * 0.5f, w * 0.88f - q / 2, h * 0.68f, p);
            return;
        }
        // Wi-Fi: a dot and three arcs, lit up to the signal strength.
        p.setStyle(Paint.Style.FILL);
        p.setColor(net == NET_OFF ? 0x66FFFFFF : 0xFFFFFFFF);
        cv.drawCircle(cx, by, s * 0.08f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.11f);
        for (int i = 1; i <= 3; i++) {
            float r = s * (0.08f + 0.24f * i);
            boolean lit = net != NET_OFF && bars >= i + 1;   // the dot is one bar; each arc one more
            p.setColor(lit ? 0xFFFFFFFF : 0x4DFFFFFF);
            RectF oval = new RectF(cx - r, by - r, cx + r, by + r);
            cv.drawArc(oval, 225, 90, false, p);
        }
        if (net == NET_OFF) {
            p.setColor(0xFFFFFFFF);
            p.setStrokeWidth(s * 0.1f);
            cv.drawLine(w * 0.15f, h * 0.12f, w * 0.85f, h * 0.88f, p);
        }
    }

    private void drawOut(Canvas cv, int w, int h) {
        float s = Math.min(w, h);
        p.setColor(0xFFFFFFFF);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (out) {
            case OUT_BT:
            case OUT_PHONES: {
                // Headphones: a band and two ear cups.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.1f);
                RectF band = new RectF(w * 0.14f, h * 0.12f, w * 0.86f, h * 0.9f);
                cv.drawArc(band, 180, 180, false, p);
                p.setStyle(Paint.Style.FILL);
                RectF cup = new RectF(w * 0.08f, h * 0.5f, w * 0.34f, h * 0.92f);
                cv.drawRoundRect(cup, s * 0.08f, s * 0.08f, p);
                cup.set(w * 0.66f, h * 0.5f, w * 0.92f, h * 0.92f);
                cv.drawRoundRect(cup, s * 0.08f, s * 0.08f, p);
                break;
            }
            case OUT_BAR: {
                // Soundbar: a long bar with speaker dots.
                p.setStyle(Paint.Style.FILL);
                RectF bar = new RectF(w * 0.02f, h * 0.36f, w * 0.98f, h * 0.68f);
                cv.drawRoundRect(bar, s * 0.12f, s * 0.12f, p);
                p.setColor(0xFF2A2D38);
                for (int i = 0; i < 4; i++) cv.drawCircle(w * (0.2f + 0.2f * i), h * 0.52f, s * 0.055f, p);
                break;
            }
            case OUT_USB: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.1f);
                cv.drawLine(w * 0.5f, h * 0.08f, w * 0.5f, h * 0.92f, p);
                cv.drawLine(w * 0.5f, h * 0.6f, w * 0.22f, h * 0.38f, p);
                cv.drawLine(w * 0.5f, h * 0.48f, w * 0.78f, h * 0.3f, p);
                break;
            }
            default: {
                // TV speakers: a speaker with two sound waves.
                p.setStyle(Paint.Style.FILL);
                Path sp = new Path();
                sp.moveTo(w * 0.06f, h * 0.36f);
                sp.lineTo(w * 0.26f, h * 0.36f);
                sp.lineTo(w * 0.5f, h * 0.14f);
                sp.lineTo(w * 0.5f, h * 0.86f);
                sp.lineTo(w * 0.26f, h * 0.64f);
                sp.lineTo(w * 0.06f, h * 0.64f);
                sp.close();
                cv.drawPath(sp, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.09f);
                cv.drawArc(new RectF(w * 0.42f, h * 0.3f, w * 0.78f, h * 0.7f), -50, 100, false, p);
                cv.drawArc(new RectF(w * 0.4f, h * 0.12f, w * 0.98f, h * 0.88f), -50, 100, false, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }
}
