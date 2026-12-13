package com.custom.home;

import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.StatFs;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** The twelve widgets, which ones are on the home screen, and in what order. */
final class Widgets {
    private Widgets() {}

    static final int MAX = 3;

    static final String[] KINDS = {"weather", "nowplaying", "clock", "note", "photos", "countdown",
            "sunmoon", "air", "worldclocks", "status", "quote", "screentime"};

    private static final String[] TITLES = {"Weather", "Now playing", "Clock", "Family note", "Photo frame", "Countdown",
            "Sun and moon", "Air quality", "World clocks", "TV status", "Quote of the day", "Screen time"};

    private static final String[] DESCRIPTIONS = {
            "Now, today's high and low, and 4 days", "Artwork and controls for any media app",
            "Analogue face and the time in words", "Notes sent from a phone", "Photos sent from a phone",
            "Days until a date you set", "Sunrise, sunset and tonight's moon", "Air quality index and fine dust",
            "Two cities of your choice", "Memory, storage, Wi-Fi and Bluetooth", "A short line, new every morning",
            "Today's TV time and top apps"};

    static String title(String kind) {
        int i = Arrays.asList(KINDS).indexOf(kind);
        return i < 0 ? kind : TITLES[i];
    }

    static String description(String kind) {
        int i = Arrays.asList(KINDS).indexOf(kind);
        return i < 0 ? "" : DESCRIPTIONS[i];
    }

    static List<String> chosen(Context c) {
        String s = Store.prefs(c).getString(Prefs.scoped(c, "widgets"), "weather,nowplaying,note");
        List<String> out = new ArrayList<>();
        for (String k : s.split(",")) {
            if (Arrays.asList(KINDS).contains(k) && !out.contains(k) && out.size() < MAX) out.add(k);
        }
        return out;
    }

    static void setChosen(Context c, List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String k : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(k);
        }
        Store.prefs(c).edit().putString(Prefs.scoped(c, "widgets"), sb.toString()).apply();
    }

    static Widget create(Context c, String kind, Widget.Host host) {
        switch (kind) {
            case "weather": return new WeatherW(c, host);
            case "nowplaying": return new NowPlayingW(c, host);
            case "clock": return new ClockW(c, host);
            case "note": return new NoteW(c, host);
            case "photos": return new PhotosW(c, host);
            case "countdown": return new CountdownW(c, host);
            case "sunmoon": return new SunMoonW(c, host);
            case "air": return new AirW(c, host);
            case "worldclocks": return new WorldClocksW(c, host);
            case "status": return new StatusW(c, host);
            case "quote": return new QuoteW(c, host);
            default: return new ScreenTimeW(c, host);
        }
    }

    // ---------------------------------------------------------------- shared bits

    static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60_000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        long h = m / 60;
        if (h < 24) return h + " h ago";
        return (h / 24) + " d ago";
    }

    static String duration(long ms) {
        long m = ms / 60_000;
        if (m < 60) return m + " m";
        return (m / 60) + " h " + (m % 60) + " m";
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lpMargin(int w, int h, int left, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.leftMargin = left;
        p.topMargin = top;
        return p;
    }

    /** Minute timer that lines up with the clock. */
    abstract static class Ticking extends Widget {
        private final long every;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                refresh();
                long now = System.currentTimeMillis();
                postDelayed(this, every - now % every + 30);
            }
        };

        Ticking(Context c, String kind, Widget.Host host, long every) {
            super(c, kind, host);
            this.every = every;
        }

        @Override void onShow() {
            removeCallbacks(tick);
            long now = System.currentTimeMillis();
            postDelayed(tick, every - now % every + 30);
        }

        @Override void onHide() { removeCallbacks(tick); }
    }

    // ---------------------------------------------------------------- 1 weather

    static final class WeatherW extends Widget {
        private final TextView city, temp, desc, range;
        private final Draw icon, sky;
        private final LinearLayout hours;
        private int iconKind = Sky.CLOUD;
        private boolean daytime = true;
        private final Paint skyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF skyRect = new RectF();
        private final Runnable poll = new Runnable() {
            @Override public void run() {
                Weather.refresh(getContext(), false);
                postDelayed(this, Weather.FRESH_MS);
            }
        };

        WeatherW(Context c, Widget.Host h) {
            super(c, "weather", h);
            // The sky of the current conditions, between the glass and the writing. It stays
            // see-through so each glass style still shows (least of all in Solid).
            sky = new Draw(c, (cv, w, ht, p) -> paintSky(cv, w, ht));
            addView(sky, 1, new LayoutParams(-1, -1));

            LinearLayout col = column(c);
            FrameLayout top = new FrameLayout(c);

            LinearLayout left = column(c);
            city = text(c, 12.5f, 600, Ui.INK);
            city.setMaxWidth(Widget.wd(130));
            left.addView(city);
            temp = text(c, 44, 200, Ui.INK);
            temp.setIncludeFontPadding(false);
            left.addView(temp, lpMargin(-2, -2, -Widget.wd(2), Widget.wd(4)));
            top.addView(left, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.TOP));

            LinearLayout right = column(c);
            right.setGravity(Gravity.END);
            icon = new Draw(c, (cv, w, ht, p) -> Sky.drawWeather(cv, iconKind, 0, 0, Math.min(w, ht), p));
            right.addView(icon, endAligned(Widget.wd(34), Widget.wd(34), 0));
            desc = text(c, 11.5f, 600, Ui.INK);
            desc.setMaxWidth(Widget.wd(110));
            right.addView(desc, endAligned(-2, -2, Widget.wd(5)));
            range = text(c, 10.5f, 500, Ui.INK_SOFT);
            right.addView(range, endAligned(-2, -2, Widget.wd(1)));
            top.addView(right, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP));
            col.addView(top, lp(-1, -2));

            View line = new View(c);
            line.setBackgroundColor(0x33FFFFFF);
            col.addView(line, lpMargin(-1, Math.max(1, Ui.dp(0.6f)), 0, Widget.wd(9)));
            hours = row(c);
            col.addView(hours, lpMargin(-1, -2, 0, Widget.wd(8)));
            content.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }

        private static LinearLayout.LayoutParams endAligned(int w, int h, int top) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
            p.gravity = Gravity.END;
            p.topMargin = top;
            return p;
        }

        @Override float heightDp() { return 162; }

        @Override void onShow() {
            removeCallbacks(poll);
            post(poll);
        }

        @Override void onHide() { removeCallbacks(poll); }

        @Override void onStoreChanged(String what) {
            if (what.equals("weather")) refresh();
            if (what.equals("city")) { refresh(); Weather.refresh(getContext(), true); }
        }

        @Override List<OptionsMenu.Item> options() {
            List<OptionsMenu.Item> l = new ArrayList<>();
            l.add(new OptionsMenu.Item("Change city", host::openPhonePage));
            l.add(new OptionsMenu.Item("Update now", () -> Weather.refresh(getContext(), true)));
            return l;
        }

        /** Top and bottom colours of the sky for these conditions. */
        private int[] skyColours() {
            boolean d = daytime;
            switch (iconKind) {
                case Sky.SUN:    return new int[]{0xFF2C78D4, 0xFF67AEEC};
                case Sky.MOON:   return new int[]{0xFF0D1736, 0xFF2A3B66};
                case Sky.PARTLY: return d ? new int[]{0xFF4A77A8, 0xFF8EADCB} : new int[]{0xFF19233F, 0xFF3A4762};
                case Sky.FOG:    return d ? new int[]{0xFF6E7A86, 0xFFA4ADB6} : new int[]{0xFF2A3036, 0xFF4B535B};
                case Sky.RAIN:   return d ? new int[]{0xFF384B63, 0xFF62768C} : new int[]{0xFF1B2433, 0xFF36445A};
                case Sky.SNOW:   return d ? new int[]{0xFF7A8EA5, 0xFFB9C6D4} : new int[]{0xFF384457, 0xFF5F6C80};
                case Sky.STORM:  return d ? new int[]{0xFF2A2C47, 0xFF4B4D6C} : new int[]{0xFF15162A, 0xFF30324D};
                default:         return d ? new int[]{0xFF5B6C81, 0xFF909EAF} : new int[]{0xFF212935, 0xFF3D4757};
            }
        }

        private void paintSky(Canvas cv, int w, int h) {
            if (w <= 0 || h <= 0) return;
            // How much of the sky shows: liquid glass stays clearest, solid is fully coloured.
            int alpha = Ui.glassMode == 3 ? 150 : Ui.glassMode == 2 || Ui.glassMode == 4 ? 255 : Ui.glassMode == 1 ? 165 : 185;
            int[] sk = skyColours();
            float r = Ui.dp(15.4f);
            skyRect.set(0, 0, w, h);
            skyPaint.setShader(new LinearGradient(0, 0, 0, h, sk[0], sk[1], Shader.TileMode.CLAMP));
            skyPaint.setAlpha(alpha);
            cv.drawRoundRect(skyRect, r, r, skyPaint);
            // A soft glow from the sun or moon, up behind the icon.
            if (iconKind == Sky.SUN || iconKind == Sky.MOON || iconKind == Sky.PARTLY) {
                int glow = iconKind == Sky.MOON || !daytime ? 0x40B8C8FF : 0x66FFE7A8;
                float cx = w - Widget.wd(30), cy = Widget.wd(26), rad = w * 0.55f;
                skyPaint.setShader(new RadialGradient(cx, cy, rad, glow, 0x00FFFFFF, Shader.TileMode.CLAMP));
                skyPaint.setAlpha(255);
                cv.save();
                Path clip = new Path();
                clip.addRoundRect(skyRect, r, r, Path.Direction.CW);
                cv.clipPath(clip);
                cv.drawCircle(cx, cy, rad, skyPaint);
                cv.restore();
            }
            skyPaint.setShader(null);
        }

        @Override void bind() {
            Context c = getContext();
            Store.City place = Store.city(c);
            Weather.Now n = Weather.cached(c);
            if (n == null) {
                city.setText(place.name);
                temp.setText("—");
                desc.setText("Loading");
                range.setText("Needs the internet");
                iconKind = Sky.CLOUD;
                daytime = true;
                icon.invalidate();
                sky.invalidate();
                hours.removeAllViews();
                return;
            }
            long age = System.currentTimeMillis() - n.fetched;
            city.setText(place.name);
            temp.setText(Weather.deg(n.temp));
            desc.setText(age > 2 * 3_600_000L ? "Updated " + ago(n.fetched) : Weather.describe(n.code));
            range.setText(n.max.length > 0 ? "H " + Weather.deg(n.max[0]) + "   L " + Weather.deg(n.min[0])
                    : "Feels " + Weather.deg(n.feels));
            iconKind = Sky.iconFor(n.code, n.day);
            daytime = n.day;
            icon.invalidate();
            sky.invalidate();
            hours.removeAllViews();
            if (n.hours.length > 1) {
                // The next hours, as on a phone's weather widget. "Now" only while the reading is fresh.
                boolean h24 = android.text.format.DateFormat.is24HourFormat(c);
                for (int i = 0; i < Math.min(5, n.hours.length); i++) {
                    String label;
                    if (i == 0 && age < 90 * 60_000L) label = "Now";
                    else label = hourLabel(n.hours[i], h24);
                    addSlot(label, Sky.iconFor(n.hourCodes[i], n.hourDay[i]), n.hourTemps[i], i == 0);
                }
            } else {
                // An older cached reading without hours: the next days instead.
                SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
                SimpleDateFormat out = new SimpleDateFormat("EEE", Locale.getDefault());
                for (int i = 1; i < Math.min(5, n.days.length); i++) {
                    String label;
                    try { label = out.format(in.parse(n.days[i])); } catch (Exception e) { label = ""; }
                    addSlot(label, Sky.iconFor(n.codes[i], true), n.max[i], false);
                }
            }
        }

        private static String hourLabel(String hh, boolean h24) {
            try {
                int v = Integer.parseInt(hh);
                if (h24) return hh;
                int x = v % 12 == 0 ? 12 : v % 12;
                return x + (v < 12 ? "AM" : "PM");
            } catch (Exception e) {
                return hh;
            }
        }

        private void addSlot(String label, final int kind, double t, boolean first) {
            Context c = getContext();
            LinearLayout s = column(c);
            s.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView name = text(c, 9.5f, 600, first ? Ui.INK : Ui.INK_MUTE);
            name.setGravity(Gravity.CENTER);
            name.setText(label);
            s.addView(name);
            Draw ic = new Draw(c, (cv, w, ht, p) -> Sky.drawWeather(cv, kind, (w - Math.min(w, ht)) / 2f, 0, Math.min(w, ht), p));
            s.addView(ic, lpMargin(-1, Widget.wd(15), 0, Widget.wd(4)));
            TextView v = text(c, 11, 600, Ui.INK);
            v.setGravity(Gravity.CENTER);
            v.setText(Weather.deg(t));
            s.addView(v, lpMargin(-2, -2, 0, Widget.wd(4)));
            hours.addView(s, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    // ---------------------------------------------------------------- 2 now playing

    static final class NowPlayingW extends Widget implements NowPlaying.Listener {
        private final NowPlaying np;
        private final TextView title, artist, app;
        private final Draw art, progress, backdrop, controls;
        /** Tiny copy of the artwork, stretched for a soft coloured backdrop; and its main colour. */
        private android.graphics.Bitmap blur;
        private android.graphics.Bitmap blurFrom;
        private int accent = 0xFF1DB954;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                progress.invalidate();
                if (np.playing && shown) postDelayed(this, 1000);
            }
        };

        NowPlayingW(Context c, Widget.Host h) {
            super(c, "nowplaying", h);
            np = new NowPlaying(c, this);

            // Behind the content: the cover, blurred and darkened, so the card takes its colours.
            backdrop = new Draw(c, (cv, w, ht, p) -> {
                if (blur == null || !np.hasMedia()) return;
                float rad = Ui.dp(15.4f);
                android.graphics.BitmapShader s = new android.graphics.BitmapShader(blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                android.graphics.Matrix m = new android.graphics.Matrix();
                float k = Math.max(w / (float) blur.getWidth(), ht / (float) blur.getHeight()) * 1.15f;
                m.setScale(k, k);
                m.postTranslate((w - blur.getWidth() * k) / 2f, (ht - blur.getHeight() * k) / 2f);
                s.setLocalMatrix(m);
                p.setShader(s);
                boolean liquid = Ui.glassMode == 3;   // let the glass lens show through
                p.setAlpha(liquid ? 70 : 150);
                cv.drawRoundRect(0, 0, w, ht, rad, rad, p);
                p.setAlpha(255);
                p.setShader(new LinearGradient(0, 0, w, 0, liquid ? 0x1405070C : 0x8C05070C, liquid ? 0x5905070C : 0xD905070C, Shader.TileMode.CLAMP));
                cv.drawRoundRect(0, 0, w, ht, rad, rad, p);
                p.setShader(null);
            });
            addView(backdrop, 1, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout outer = column(c);
            outer.setClipChildren(false);   // the bar reaches past the column to line up with the card
            outer.setClipToPadding(false);
            LinearLayout r = row(c);
            art = new Draw(c, (cv, w, ht, p) -> {
                float rad = Widget.wd(10);
                if (np.art != null && np.hasMedia()) {
                    android.graphics.BitmapShader s = new android.graphics.BitmapShader(np.art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    float k = Math.max(w / (float) np.art.getWidth(), ht / (float) np.art.getHeight());
                    m.setScale(k, k);
                    m.postTranslate((w - np.art.getWidth() * k) / 2f, (ht - np.art.getHeight() * k) / 2f);
                    s.setLocalMatrix(m);
                    p.setShader(s);
                    cv.drawRoundRect(0, 0, w, ht, rad, rad, p);
                    p.setShader(null);
                } else {
                    p.setShader(new LinearGradient(0, 0, w, ht, 0xFF3B4A6B, 0xFF1C2333, Shader.TileMode.CLAMP));
                    cv.drawRoundRect(0, 0, w, ht, rad, rad, p);
                    p.setShader(null);
                    p.setColor(0xCCFFFFFF);
                    float cx = w * 0.46f, cy = ht * 0.64f;
                    cv.drawCircle(cx, cy, w * 0.1f, p);
                    cv.drawRect(cx + w * 0.07f, ht * 0.28f, cx + w * 0.1f, cy, p);
                    cv.drawRect(cx + w * 0.07f, ht * 0.28f, cx + w * 0.24f, ht * 0.34f, p);
                }
                // Paused: dim the cover and show a play sign on it.
                if (np.hasMedia() && !np.playing) {
                    p.setColor(0x80000000);
                    cv.drawRoundRect(0, 0, w, ht, rad, rad, p);
                    p.setColor(0xF2FFFFFF);
                    float cx = w / 2f, cy = ht / 2f, a = w * 0.14f;
                    android.graphics.Path tri = new android.graphics.Path();
                    tri.moveTo(cx - a * 0.7f, cy - a);
                    tri.lineTo(cx + a, cy);
                    tri.lineTo(cx - a * 0.7f, cy + a);
                    tri.close();
                    cv.drawPath(tri, p);
                }
            });
            r.addView(art, lp(Widget.wd(76), Widget.wd(76)));

            LinearLayout col = column(c);
            app = text(c, 10, 600, Ui.INK_FAINT);
            title = text(c, 16, 700, Ui.INK);
            artist = text(c, 12, 500, Ui.INK_MUTE);
            title.setPadding(0, Widget.wd(4), 0, 0);
            artist.setPadding(0, Widget.wd(2), 0, 0);
            col.addView(app);
            col.addView(title);
            col.addView(artist);
            // Previous · play/pause · next: real buttons. While the card is selected, Left and Right
            // move between them and OK presses the one that is lit.
            controls = new Draw(c, (cv, w, ht, p) -> {
                if (!np.hasMedia()) return;
                boolean on = hasFocus() || isFocused();
                float cy = ht / 2f, R = ht * 0.38f, gap = ht * 1.12f;
                for (int b = 0; b < 3; b++) {
                    float cx = R + Widget.wd(3) + b * gap;
                    boolean lit = on && sel == b;
                    float k = press(b);
                    float rr = R * k;
                    if (lit) {
                        p.setStyle(android.graphics.Paint.Style.STROKE);
                        p.setStrokeWidth(Widget.wd(2));
                        p.setColor(0x73FFFFFF);
                        cv.drawCircle(cx, cy, rr + Widget.wd(3.5f), p);
                        p.setStyle(android.graphics.Paint.Style.FILL);
                    }
                    p.setColor(lit ? 0xFFFFFFFF : b == 1 ? 0xE6FFFFFF : 0x29FFFFFF);
                    cv.drawCircle(cx, cy, rr, p);
                    p.setColor(lit || b == 1 ? 0xFF0B0D12 : 0xF2FFFFFF);
                    float s = rr * 0.42f;
                    if (b == 1) {
                        if (np.playing) {
                            float bw = s * 0.36f, bh = s * 0.95f;
                            cv.drawRoundRect(cx - bw * 1.7f, cy - bh, cx - bw * 0.5f, cy + bh, bw * 0.3f, bw * 0.3f, p);
                            cv.drawRoundRect(cx + bw * 0.5f, cy - bh, cx + bw * 1.7f, cy + bh, bw * 0.3f, bw * 0.3f, p);
                        } else {
                            android.graphics.Path tri = new android.graphics.Path();
                            tri.moveTo(cx - s * 0.6f, cy - s * 1f);
                            tri.lineTo(cx + s * 1f, cy);
                            tri.lineTo(cx - s * 0.6f, cy + s * 1f);
                            tri.close();
                            cv.drawPath(tri, p);
                        }
                    } else {
                        skip(cv, p, cx + (b == 0 ? -s * 0.15f : s * 0.15f), cy, s * 0.95f, b == 2);
                    }
                }
            });
            col.addView(controls, lpMargin(Widget.wd(150), Widget.wd(34), 0, Widget.wd(7)));
            r.addView(col, lpMargin(0, -2, Widget.wd(14), 0));
            ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1f;
            ((LinearLayout.LayoutParams) col.getLayoutParams()).gravity = android.view.Gravity.CENTER_VERTICAL;
            outer.addView(r);

            // Progress with elapsed and remaining time, in the cover's colour. Down from the buttons
            // lights it; then Left and Right skip back or ahead 10 seconds.
            progress = new Draw(c, (cv, w, ht, p) -> {
                if (np.duration <= 0 || !np.hasMedia()) return;
                boolean lit = (hasFocus() || isFocused()) && sel == 3;
                long pos = Math.max(0, Math.min(np.duration, np.positionNow()));
                // Room all round for the knob's halo, so it is never cut at the edges.
                float barH = Widget.wd(lit ? 6 : 4), barY = Widget.wd(12) - barH / 2f;
                float pad = Widget.wd(11);
                float bw = w - pad * 2;
                p.setColor(lit ? 0x4DFFFFFF : 0x33FFFFFF);
                cv.drawRoundRect(pad, barY, pad + bw, barY + barH, barH / 2f, barH / 2f, p);
                float f = pos / (float) np.duration;
                p.setColor(lit ? 0xFFFFFFFF : accent);
                cv.drawRoundRect(pad, barY, pad + Math.max(barH, bw * f), barY + barH, barH / 2f, barH / 2f, p);
                float kx = pad + Math.max(barH / 2f, bw * f), ky = barY + barH / 2f;
                if (lit) {
                    p.setColor(0x59FFFFFF);
                    cv.drawCircle(kx, ky, Widget.wd(10), p);
                }
                p.setColor(0xFFFFFFFF);
                cv.drawCircle(kx, ky, Widget.wd(lit ? 6.5f : 4.4f), p);
                p.setTextSize(Widget.wd(10.5f));
                p.setColor(lit ? 0xE6FFFFFF : 0x99FFFFFF);
                p.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, lit ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
                float ty = ht - Widget.wd(2);
                p.setTextAlign(android.graphics.Paint.Align.LEFT);
                cv.drawText(clock(pos), pad, ty, p);
                p.setTextAlign(android.graphics.Paint.Align.RIGHT);
                cv.drawText("-" + clock(np.duration - pos), w - pad, ty, p);
                if (lit) {
                    p.setTextAlign(android.graphics.Paint.Align.CENTER);
                    p.setColor(0xB3FFFFFF);
                    p.setTypeface(android.graphics.Typeface.DEFAULT);
                    cv.drawText("◀  10 s  ▶", w / 2f, ty, p);
                }
                p.setTextAlign(android.graphics.Paint.Align.LEFT);
            });
            LinearLayout.LayoutParams plp = lpMargin(-1, Widget.wd(34), -Widget.wd(11), Widget.wd(4));
            plp.rightMargin = -Widget.wd(11);
            outer.addView(progress, plp);
            content.addView(outer, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override float heightDp() { return 150; }

        private static void skip(android.graphics.Canvas cv, android.graphics.Paint p, float cx, float cy, float s, boolean next) {
            float d = next ? 1 : -1;
            android.graphics.Path a = new android.graphics.Path();
            a.moveTo(cx - d * s * 0.9f, cy - s * 0.8f);
            a.lineTo(cx + d * s * 0.3f, cy);
            a.lineTo(cx - d * s * 0.9f, cy + s * 0.8f);
            a.close();
            cv.drawPath(a, p);
            float bx = cx + d * s * 0.45f;
            cv.drawRect(Math.min(bx, bx + d * s * 0.28f), cy - s * 0.8f, Math.max(bx, bx + d * s * 0.28f), cy + s * 0.8f, p);
        }

        private static String clock(long ms) {
            long t = Math.max(0, ms / 1000);
            return (t / 60) + ":" + (t % 60 < 10 ? "0" : "") + (t % 60);
        }

        /** Rebuild the blurred backdrop and accent colour when the artwork changes. */
        private void tint() {
            if (np.art == blurFrom) return;
            blurFrom = np.art;
            blur = null;
            accent = 0xFF1DB954;
            if (np.art == null) return;
            try {
                android.graphics.Bitmap src = np.art.getConfig() == android.graphics.Bitmap.Config.HARDWARE
                        ? np.art.copy(android.graphics.Bitmap.Config.ARGB_8888, false) : np.art;
                blur = android.graphics.Bitmap.createScaledBitmap(src, 6, 6, true);
                android.graphics.Bitmap one = android.graphics.Bitmap.createScaledBitmap(blur, 1, 1, true);
                float[] hsv = new float[3];
                android.graphics.Color.colorToHSV(one.getPixel(0, 0), hsv);
                hsv[1] = Math.min(1f, Math.max(0.45f, hsv[1] * 1.4f));
                hsv[2] = Math.max(0.85f, hsv[2]);
                accent = android.graphics.Color.HSVToColor(hsv);
            } catch (Throwable e) {
                blur = null;
            }
        }

        @Override void onShow() { np.start(); }

        @Override void onHide() {
            np.stop();
            removeCallbacks(tick);
        }

        @Override public void onNowPlaying() {
            refresh();
            removeCallbacks(tick);
            if (np.playing && shown) post(tick);
        }

        /** Which part is lit while the card is selected: 0 previous, 1 play/pause, 2 next, 3 the bar. */
        private int sel = 1;
        private int pressed = -1;
        private long pressedAt;

        /** A short squeeze on the button just pressed. */
        private float press(int b) {
            if (b != pressed) return 1f;
            float t = (System.currentTimeMillis() - pressedAt) / 220f;
            if (t >= 1f) { pressed = -1; return 1f; }
            controls.postInvalidateOnAnimation();
            return 1f - 0.16f * (float) Math.sin(Math.PI * t);
        }

        private void squeeze(int b) {
            pressed = b;
            pressedAt = System.currentTimeMillis();
            controls.invalidate();
        }

        @Override protected void onFocusChanged(boolean gain, int dir, android.graphics.Rect prev) {
            super.onFocusChanged(gain, dir, prev);
            sel = 1;
            controls.invalidate();
            progress.invalidate();
        }

        @Override boolean onKey(int code) {
            if (!np.hasMedia()) return false;
            boolean bar = np.duration > 0;
            switch (code) {
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                    if (sel == 3) np.seekTo(np.positionNow() - 10_000);
                    else if (sel > 0) sel--;
                    else return false;
                    break;
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (sel == 3) np.seekTo(np.positionNow() + 10_000);
                    else if (sel < 2) sel++;
                    else return false;
                    break;
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                    if (sel < 3 && bar) sel = 3;
                    else return false;
                    break;
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                    if (sel == 3) sel = 1;
                    else return false;
                    break;
                default:
                    return false;
            }
            controls.invalidate();
            progress.invalidate();
            return true;
        }

        @Override String hint() { return "◀ ▶ choose · OK to press · ▼ to seek · hold OK for more"; }

        @Override void onOk() {
            if (!np.hasMedia()) { host.say("Nothing is playing"); return; }
            if (sel == 0) { np.previous(); squeeze(0); }
            else if (sel == 2) { np.next(); squeeze(2); }
            else { np.toggleNow(); squeeze(1); refresh(); onNowPlaying(); }
        }

        @Override List<OptionsMenu.Item> options() {
            List<OptionsMenu.Item> l = new ArrayList<>();
            if (np.hasMedia()) {
                l.add(new OptionsMenu.Item(np.playing ? "Pause" : "Play", np::playPause));
                l.add(new OptionsMenu.Item("Next", np::next));
                l.add(new OptionsMenu.Item("Previous", np::previous));
                l.add(new OptionsMenu.Item("Open " + np.appLabel, () -> host.launchPackage(np.pkg)));
            }
            return l;
        }

        @Override void bind() {
            boolean media = np.allowed() && np.hasMedia();
            if (!np.allowed()) {
                app.setText("NOW PLAYING");
                title.setText("Not allowed yet");
                artist.setText("Needs media access");
            } else if (!np.hasMedia()) {
                app.setText("NOW PLAYING");
                title.setText("Nothing playing");
                artist.setText("Music and videos show here");
            } else {
                app.setText((np.playing ? "Playing on " : "Paused · ") + np.appLabel);
                title.setText(np.title);
                artist.setText(np.artist == null ? "" : np.artist);
            }
            tint();
            controls.setVisibility(media ? VISIBLE : GONE);
            progress.setVisibility(media && np.duration > 0 ? VISIBLE : GONE);
            backdrop.invalidate();
            art.invalidate();
            controls.invalidate();
            progress.invalidate();
        }
    }

    // ---------------------------------------------------------------- 3 clock

    static final class ClockW extends Ticking {
        private final Draw face;
        private final TextView words, sub;

        ClockW(Context c, Widget.Host h) {
            super(c, "clock", h, 60_000);
            LinearLayout r = row(c);
            face = new Draw(c, (cv, w, ht, p) -> {
                Calendar now = Calendar.getInstance();
                float cx = w / 2f, cy = ht / 2f, rad = Math.min(w, ht) / 2f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1FFFFFFF);
                cv.drawCircle(cx, cy, rad, p);
                p.setColor(0x8CFFFFFF);
                for (int i = 0; i < 12; i++) {
                    double a = Math.PI * 2 * i / 12;
                    float len = i % 3 == 0 ? rad * 0.16f : rad * 0.07f;
                    p.setStrokeWidth(i % 3 == 0 ? Widget.wd(1.6f) : Widget.wd(1));
                    cv.drawLine(cx + (float) Math.sin(a) * (rad - Widget.wd(4)), cy - (float) Math.cos(a) * (rad - Widget.wd(4)),
                            cx + (float) Math.sin(a) * (rad - Widget.wd(4) - len), cy - (float) Math.cos(a) * (rad - Widget.wd(4) - len), p);
                }
                p.setStrokeCap(Paint.Cap.ROUND);
                double m = now.get(Calendar.MINUTE);
                double hr = now.get(Calendar.HOUR) + m / 60.0;
                p.setColor(0xFFFFFFFF);
                p.setStrokeWidth(Widget.wd(2.6f));
                double ah = Math.PI * 2 * hr / 12;
                cv.drawLine(cx, cy, cx + (float) Math.sin(ah) * rad * 0.5f, cy - (float) Math.cos(ah) * rad * 0.5f, p);
                p.setStrokeWidth(Widget.wd(1.8f));
                double am = Math.PI * 2 * m / 60;
                cv.drawLine(cx, cy, cx + (float) Math.sin(am) * rad * 0.74f, cy - (float) Math.cos(am) * rad * 0.74f, p);
                p.setColor(0xFFFFB86B);
                cv.drawCircle(cx, cy, Widget.wd(2.4f), p);
            });
            r.addView(face, lp(Widget.wd(60), Widget.wd(60)));
            LinearLayout col = column(c);
            words = text(c, 14, 600, Ui.INK);
            words.setSingleLine(false);
            words.setMaxLines(2);
            words.setLineSpacing(Widget.wd(2), 1f);
            sub = text(c, 11, 500, Ui.INK_MUTE);
            sub.setPadding(0, Widget.wd(4), 0, 0);
            col.addView(words);
            col.addView(sub);
            r.addView(col, lpMargin(-1, -2, Widget.wd(14), 0));
            content.addView(r, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void bind() {
            Calendar now = Calendar.getInstance();
            words.setText(inWords(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE)));
            sub.setText(new SimpleDateFormat("EEEE", Locale.getDefault()).format(now.getTime()));
            face.invalidate();
        }

        static String inWords(int hour, int minute) {
            String[] n = {"twelve", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven"};
            int m = (minute + 2) / 5 * 5, h = hour;
            if (m == 60) { m = 0; h++; }
            if (m == 0) return "It's " + n[h % 12] + " o'clock";
            String[] w = {"", "five", "ten", "quarter", "twenty", "twenty-five", "half"};
            if (m <= 30) return "It's " + w[m / 5] + " past " + n[h % 12];
            return "It's " + w[(60 - m) / 5] + " to " + n[(h + 1) % 12];
        }
    }

    // ---------------------------------------------------------------- 4 family note

    static final class NoteW extends Widget {
        private final TextView caption, body;
        private long shownAt;

        NoteW(Context c, Widget.Host h) {
            super(c, "note", h);
            LinearLayout col = column(c);
            caption = text(c, 11, 500, Ui.INK_MUTE);
            body = text(c, 14, 500, Ui.INK);
            body.setSingleLine(false);
            body.setMaxLines(3);
            body.setLineSpacing(Widget.wd(1.5f), 1f);
            body.setPadding(0, Widget.wd(4), 0, 0);
            col.addView(caption);
            col.addView(body);
            content.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void onStoreChanged(String what) {
            if (!what.equals("note")) return;
            refresh();
        }

        @Override void onOk() { host.openPhonePage(); }

        @Override List<OptionsMenu.Item> options() {
            List<OptionsMenu.Item> l = new ArrayList<>();
            l.add(new OptionsMenu.Item("Send a note from your phone", host::openPhonePage));
            if (!Store.notes(getContext()).isEmpty()) {
                l.add(new OptionsMenu.Item("Clear notes", () -> Store.clearNotes(getContext())));
            }
            return l;
        }

        @Override void bind() {
            List<Store.Note> notes = Store.notes(getContext());
            if (notes.isEmpty()) {
                caption.setText("Family note");
                body.setText("No notes yet. Press OK to send one from a phone.");
                body.setTextColor(Ui.INK_MUTE);
                body.setTextSize(13);
                shownAt = 0;
                return;
            }
            Store.Note n = notes.get(0);
            caption.setText((n.from.isEmpty() ? "Note" : n.from) + " · " + ago(n.at));
            body.setText(n.text);
            body.setTextColor(Ui.INK);
            body.setTextSize(n.text.length() > 70 ? 12 : 14);
            if (shownAt != 0 && n.at > shownAt && shown) {
                // A new note arrived: a gentle bounce draws the eye.
                setScaleX(1.08f);
                setScaleY(1.08f);
                animate().scaleX(isFocused() ? 1.045f : 1f).scaleY(isFocused() ? 1.045f : 1f)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).setDuration(520).start();
            }
            shownAt = n.at;
        }
    }

    // ---------------------------------------------------------------- 5 photo frame

    static final class PhotosW extends Widget {
        private final ImageView a, b;
        private final TextView caption, empty;
        private final View scrim;
        private boolean showingA, loading;
        private int index;
        private final Runnable next = new Runnable() {
            @Override public void run() {
                advance();
                postDelayed(this, 20_000);
            }
        };

        PhotosW(Context c, Widget.Host h) {
            super(c, "photos", h);
            FrameLayout frame = new FrameLayout(c);
            frame.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Widget.wd(20)); }
            });
            frame.setClipToOutline(true);
            a = new ImageView(c);
            b = new ImageView(c);
            a.setScaleType(ImageView.ScaleType.CENTER_CROP);
            b.setScaleType(ImageView.ScaleType.CENTER_CROP);
            b.setAlpha(0f);
            frame.addView(a, new FrameLayout.LayoutParams(-1, -1));
            frame.addView(b, new FrameLayout.LayoutParams(-1, -1));
            scrim = new View(c);
            scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x99000000, 0}));
            frame.addView(scrim, new FrameLayout.LayoutParams(-1, Widget.wd(40), Gravity.BOTTOM));
            addView(frame, 1, new FrameLayout.LayoutParams(-1, -1));
            caption = text(c, 10, 600, Ui.INK_SOFT);
            content.addView(caption, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
            empty = text(c, 13, 500, Ui.INK_MUTE);
            empty.setSingleLine(false);
            empty.setMaxLines(3);
            empty.setText("Photo frame\nNo photos yet. Press OK to send some from a phone.");
            content.addView(empty, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        }

        @Override void onShow() {
            removeCallbacks(next);
            postDelayed(next, 20_000);
        }

        @Override void onHide() { removeCallbacks(next); }

        @Override void onStoreChanged(String what) {
            if (what.equals("photos")) { index = 0; refresh(); }
        }

        @Override void onOk() { host.openPhonePage(); }

        @Override List<OptionsMenu.Item> options() {
            List<OptionsMenu.Item> l = new ArrayList<>();
            l.add(new OptionsMenu.Item("Send photos from your phone", host::openPhonePage));
            if (PhoneServer.MyPhotos.count(getContext()) > 1) l.add(new OptionsMenu.Item("Next photo", this::advance));
            return l;
        }

        @Override void bind() {
            int n = PhoneServer.MyPhotos.count(getContext());
            empty.setVisibility(n == 0 ? VISIBLE : GONE);
            caption.setVisibility(n == 0 ? GONE : VISIBLE);
            scrim.setVisibility(n == 0 ? GONE : VISIBLE);
            if (n == 0) {
                a.setImageDrawable(null);
                b.setImageDrawable(null);
                return;
            }
            caption.setText(n == 1 ? "1 photo" : n + " photos");
            if (a.getTag() == null && b.getTag() == null) advance();
        }

        private void advance() {
            if (loading) return;
            final File[] all = PhoneServer.MyPhotos.list(getContext());
            if (all.length == 0) return;
            loading = true;
            final File f = all[index++ % all.length];
            final int tw = Math.max(1, getWidth()), th = Math.max(1, getHeight());
            Store.BG.execute(() -> {
                Bitmap bm = decode(f, Math.max(tw, Widget.wd(WIDTH_DP)), Math.max(th, Widget.wd(84)));
                post(() -> {
                    loading = false;
                    if (bm != null) swap(bm);
                });
            });
        }

        /** Fade the new photo in over the old one; the old one is freed once it's hidden. */
        private void swap(Bitmap bm) {
            final ImageView in = showingA ? b : a, out = showingA ? a : b;
            showingA = !showingA;
            in.animate().cancel();
            Bitmap hidden = (Bitmap) in.getTag();
            in.setImageBitmap(bm);
            in.setTag(bm);
            if (hidden != null && hidden != bm) hidden.recycle();
            in.bringToFront();
            in.setAlpha(0f);
            final Bitmap under = (Bitmap) out.getTag();
            in.animate().alpha(1f).setDuration(1200).setInterpolator(Page.EASE).withEndAction(() -> {
                if (under != null && out.getTag() == under) {
                    out.setImageDrawable(null);
                    out.setTag(null);
                    under.recycle();
                }
            }).start();
            scrim.bringToFront();
        }

        private static Bitmap decode(File f, int w, int h) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int s = 1;
            while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = Bitmap.Config.HARDWARE;
            return BitmapFactory.decodeFile(f.getPath(), o);
        }
    }

    // ---------------------------------------------------------------- 6 countdown

    static final class CountdownW extends Ticking {
        private final TextView big, label, date;

        CountdownW(Context c, Widget.Host h) {
            super(c, "countdown", h, 3_600_000);
            LinearLayout r = row(c);
            big = text(c, 34, 300, Ui.INK);
            r.addView(big);
            LinearLayout col = column(c);
            label = text(c, 13, 600, Ui.INK);
            date = text(c, 11, 500, Ui.INK_MUTE);
            date.setPadding(0, Widget.wd(2), 0, 0);
            col.addView(label);
            col.addView(date);
            r.addView(col, lpMargin(-1, -2, Widget.wd(12), 0));
            content.addView(r, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void onStoreChanged(String what) { if (what.equals("countdown")) refresh(); }

        @Override void onOk() { host.openPhonePage(); }

        @Override void bind() {
            String[] cd = Store.countdown(getContext());
            if (cd == null) {
                big.setText("—");
                label.setText("No date set");
                date.setText("Press OK to set one from a phone");
                return;
            }
            Calendar target = Calendar.getInstance();
            try {
                target.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(cd[1]));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            Calendar today = Calendar.getInstance();
            today.set(Calendar.HOUR_OF_DAY, 0);
            today.set(Calendar.MINUTE, 0);
            today.set(Calendar.SECOND, 0);
            today.set(Calendar.MILLISECOND, 0);
            long days = Math.round((target.getTimeInMillis() - today.getTimeInMillis()) / 86_400_000.0);
            date.setText(new SimpleDateFormat("EEE d MMMM yyyy", Locale.getDefault()).format(target.getTime()));
            if (days > 0) {
                big.setText(String.valueOf(days));
                label.setText((days == 1 ? "day to " : "days to ") + cd[0]);
            } else if (days == 0) {
                big.setText("0");
                label.setText("Today: " + cd[0]);
            } else {
                big.setText(String.valueOf(-days));
                label.setText((days == -1 ? "day since " : "days since ") + cd[0]);
            }
        }
    }

    // ---------------------------------------------------------------- 7 sun and moon

    static final class SunMoonW extends Ticking {
        private final Draw moon;
        private final TextView caption, phase, times;
        private double age;

        SunMoonW(Context c, Widget.Host h) {
            super(c, "sunmoon", h, 30 * 60_000);
            LinearLayout r = row(c);
            moon = new Draw(c, (cv, w, ht, p) -> Sky.drawMoon(cv, w / 2f, ht / 2f, Math.min(w, ht) / 2f - Widget.wd(2), age, p));
            r.addView(moon, lp(Widget.wd(44), Widget.wd(44)));
            LinearLayout col = column(c);
            caption = text(c, 11, 500, Ui.INK_MUTE);
            phase = text(c, 13, 600, Ui.INK);
            times = text(c, 11, 500, Ui.INK_SOFT);
            phase.setPadding(0, Widget.wd(3), 0, 0);
            times.setPadding(0, Widget.wd(3), 0, 0);
            col.addView(caption);
            col.addView(phase);
            col.addView(times);
            r.addView(col, lpMargin(-1, -2, Widget.wd(12), 0));
            content.addView(r, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void onStoreChanged(String what) { if (what.equals("city")) refresh(); }

        @Override void bind() {
            Store.City city = Store.city(getContext());
            age = Sky.moonAge(System.currentTimeMillis());
            caption.setText(city.name);
            phase.setText(Sky.phaseName(age) + " · " + Math.round(Sky.illumination(age) * 100) + "%");
            int[] sun = Sky.sunTimes(Calendar.getInstance(), city.lat, city.lon);
            boolean is24 = DateFormat.is24HourFormat(getContext());
            times.setText("Sunrise " + Sky.hm(sun[0], is24) + " · Set " + Sky.hm(sun[1], is24));
            moon.invalidate();
        }
    }

    // ---------------------------------------------------------------- 8 air quality

    static final class AirW extends Widget {
        private final TextView caption, big, word, detail;
        private final View dot;
        private final GradientDrawable dotBg = new GradientDrawable();

        AirW(Context c, Widget.Host h) {
            super(c, "air", h);
            LinearLayout col = column(c);
            caption = text(c, 11, 500, Ui.INK_MUTE);
            col.addView(caption);
            LinearLayout r = row(c);
            dot = new View(c);
            dotBg.setShape(GradientDrawable.OVAL);
            dot.setBackground(dotBg);
            r.addView(dot, lp(Widget.wd(10), Widget.wd(10)));
            big = text(c, 30, 300, Ui.INK);
            big.setPadding(Widget.wd(8), 0, Widget.wd(10), 0);
            r.addView(big);
            LinearLayout side = column(c);
            word = text(c, 13, 600, Ui.INK);
            detail = text(c, 11, 500, Ui.INK_MUTE);
            detail.setPadding(0, Widget.wd(2), 0, 0);
            side.addView(word);
            side.addView(detail);
            r.addView(side);
            col.addView(r, lpMargin(-1, -2, 0, Widget.wd(4)));
            content.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void onShow() { Weather.refresh(getContext(), false); }

        @Override void onStoreChanged(String what) {
            if (what.equals("air") || what.equals("city")) refresh();
        }

        @Override void bind() {
            Context c = getContext();
            caption.setText("Air quality · " + Store.city(c).name);
            Weather.Air a = Weather.cachedAir(c);
            if (a == null) {
                big.setText("—");
                word.setText("Loading");
                detail.setText("Needs the internet");
                dotBg.setColor(0x66FFFFFF);
                return;
            }
            big.setText(String.valueOf(a.aqi));
            word.setText(Weather.aqiWord(a.aqi));
            detail.setText("PM2.5 " + Math.round(a.pm25) + " µg/m³ · US AQI");
            dotBg.setColor(Weather.aqiColor(a.aqi));
        }
    }

    // ---------------------------------------------------------------- 9 world clocks

    static final class WorldClocksW extends Ticking {
        private final TextView[] city = new TextView[2], time = new TextView[2], diff = new TextView[2];

        WorldClocksW(Context c, Widget.Host h) {
            super(c, "worldclocks", h, 60_000);
            LinearLayout r = row(c);
            r.setGravity(Gravity.TOP);
            for (int i = 0; i < 2; i++) {
                LinearLayout col = column(c);
                city[i] = text(c, 11, 500, Ui.INK_MUTE);
                time[i] = text(c, 22, 300, Ui.INK);
                diff[i] = text(c, 10, 500, Ui.INK_FAINT);
                time[i].setPadding(0, Widget.wd(3), 0, Widget.wd(2));
                col.addView(city[i]);
                col.addView(time[i]);
                col.addView(diff[i]);
                r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            content.addView(r, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void onStoreChanged(String what) { if (what.equals("clocks")) refresh(); }

        @Override List<OptionsMenu.Item> options() {
            List<OptionsMenu.Item> l = new ArrayList<>();
            l.add(new OptionsMenu.Item("Choose cities", host::openPhonePage));
            return l;
        }

        @Override void bind() {
            String[] zones = Store.worldClocks(getContext());
            long now = System.currentTimeMillis();
            TimeZone here = TimeZone.getDefault();
            Calendar local = Calendar.getInstance();
            boolean is24 = DateFormat.is24HourFormat(getContext());
            for (int i = 0; i < 2; i++) {
                TimeZone tz = TimeZone.getTimeZone(zones[i]);
                city[i].setText(cityName(zones[i]));
                SimpleDateFormat f = new SimpleDateFormat(is24 ? "H:mm" : "h:mm a", Locale.getDefault());
                f.setTimeZone(tz);
                time[i].setText(f.format(now));
                int mins = (tz.getOffset(now) - here.getOffset(now)) / 60_000;
                Calendar there = Calendar.getInstance(tz);
                int dayDiff = there.get(Calendar.DAY_OF_YEAR) - local.get(Calendar.DAY_OF_YEAR);
                if (Math.abs(dayDiff) > 1) dayDiff = -Integer.signum(dayDiff);   // across new year
                String day = dayDiff == 0 ? "Today" : dayDiff > 0 ? "Tomorrow" : "Yesterday";
                String off = mins == 0 ? "same time" : (mins > 0 ? "+" : "−") + Math.abs(mins / 60)
                        + (mins % 60 != 0 ? ":" + String.format(Locale.ROOT, "%02d", Math.abs(mins % 60)) : "") + " h";
                diff[i].setText(day + ", " + off);
            }
        }

        static String cityName(String zone) {
            Map<String, String> names = new java.util.HashMap<>();
            names.put("Asia/Kolkata", "Delhi");
            names.put("Asia/Qatar", "Doha");
            names.put("America/Argentina/Buenos_Aires", "Buenos Aires");
            names.put("America/Sao_Paulo", "São Paulo");
            if (names.containsKey(zone)) return names.get(zone);
            return zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
        }
    }

    // ---------------------------------------------------------------- 10 TV status

    static final class StatusW extends Ticking {
        private final TextView[] values = new TextView[4];

        StatusW(Context c, Widget.Host h) {
            super(c, "status", h, 30_000);
            String[] labels = {"Memory", "Storage", "Network", "Bluetooth"};
            LinearLayout col = column(c);
            for (int rr = 0; rr < 2; rr++) {
                LinearLayout r = row(c);
                r.setGravity(Gravity.TOP);
                for (int cc = 0; cc < 2; cc++) {
                    int i = rr * 2 + cc;
                    LinearLayout cell = column(c);
                    TextView l = text(c, 10, 500, Ui.INK_FAINT);
                    l.setText(labels[i]);
                    values[i] = text(c, 13, 600, Ui.INK);
                    values[i].setPadding(0, Widget.wd(1), 0, 0);
                    cell.addView(l);
                    cell.addView(values[i]);
                    r.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
                }
                col.addView(r, lpMargin(-1, -2, 0, rr == 0 ? 0 : Widget.wd(8)));
            }
            content.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        }

        @Override void bind() {
            Context c = getContext();
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            values[0].setText(Math.round(mi.availMem * 100.0 / mi.totalMem) + "% free");
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            values[1].setText(String.format(Locale.getDefault(), "%.1f GB free", fs.getAvailableBytes() / 1e9));
            values[2].setText(network(c));
            values[3].setText(bluetooth(c));
        }

        @SuppressWarnings("deprecation")
        private static String network(Context c) {
            try {
                ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
                NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                if (nc == null) return "Offline";
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    int rssi = wm.getConnectionInfo().getRssi();
                    String q = rssi >= -55 ? "Excellent" : rssi >= -67 ? "Good" : rssi >= -75 ? "Fair" : "Weak";
                    return "Wi-Fi · " + q;
                }
                return "Online";
            } catch (Exception e) {
                return "—";
            }
        }

        private static String bluetooth(Context c) {
            try {
                BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
                if (ad == null) return "None";
                if (!ad.isEnabled()) return "Off";
                boolean audio = ad.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
                        || ad.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED;
                if (audio) return "Audio connected";
                int paired = ad.getBondedDevices().size();
                return paired == 0 ? "On" : paired + " paired";
            } catch (SecurityException e) {
                return "On";
            } catch (Exception e) {
                return "—";
            }
        }
    }

    // ---------------------------------------------------------------- 11 quote of the day

    static final class QuoteW extends Ticking {
        private static final String[][] QUOTES = {
                {"Well begun is half done.", "Aristotle"},
                {"The journey of a thousand miles begins with one step.", "Lao Tzu"},
                {"It does not matter how slowly you go as long as you do not stop.", "Confucius"},
                {"We suffer more often in imagination than in reality.", "Seneca"},
                {"The best way out is always through.", "Robert Frost"},
                {"Nothing is softer or more flexible than water, yet nothing can resist it.", "Lao Tzu"},
                {"Very little is needed to make a happy life.", "Marcus Aurelius"},
                {"Luck is what happens when preparation meets opportunity.", "Seneca"},
                {"Do what you can, with what you have, where you are.", "Theodore Roosevelt"},
                {"Simplicity is the ultimate sophistication.", "Leonardo da Vinci"},
                {"Dwell on the beauty of life. Watch the stars.", "Marcus Aurelius"},
                {"What we think, we become.", "The Buddha"},
                {"Adopt the pace of nature: her secret is patience.", "Ralph Waldo Emerson"},
                {"An early-morning walk is a blessing for the whole day.", "Henry David Thoreau"},
                {"Little by little, one travels far.", "Spanish proverb"},
                {"The secret of getting ahead is getting started.", "Mark Twain"},
                {"Energy and persistence conquer all things.", "Benjamin Franklin"},
                {"Where there is love there is life.", "Mahatma Gandhi"},
                {"Be kind, for everyone you meet is fighting a hard battle.", "Ian Maclaren"},
                {"In the middle of difficulty lies opportunity.", "Albert Einstein"},
                {"The mind is everything. What you think you become.", "The Buddha"},
                {"Knowing yourself is the beginning of all wisdom.", "Aristotle"},
                {"He who has a why to live can bear almost any how.", "Friedrich Nietzsche"},
                {"No man ever steps in the same river twice.", "Heraclitus"},
                {"Happiness depends upon ourselves.", "Aristotle"},
                {"Patience is bitter, but its fruit is sweet.", "Jean-Jacques Rousseau"},
                {"Whatever you are, be a good one.", "Abraham Lincoln"},
                {"Wherever you go, go with all your heart.", "Confucius"},
                {"The quieter you become, the more you can hear.", "Rumi"},
                {"What you seek is seeking you.", "Rumi"},
                {"Live as if you were to die tomorrow. Learn as if you were to live forever.", "Mahatma Gandhi"},
                {"A smooth sea never made a skilled sailor.", "English proverb"},
                {"The best time to plant a tree was twenty years ago. The second best time is now.", "Proverb"},
                {"Not all those who wander are lost.", "J. R. R. Tolkien"},
                {"Life is really simple, but we insist on making it complicated.", "Confucius"},
                {"To know what you know and what you do not know, that is true knowledge.", "Confucius"},
                {"Time you enjoy wasting is not wasted time.", "Marthe Troly-Curtin"},
                {"The obstacle is the path.", "Zen proverb"},
                {"Act as if what you do makes a difference. It does.", "William James"},
                {"Keep your face always toward the sunshine.", "Walt Whitman"},
        };
        private final TextView quote, who;

        QuoteW(Context c, Widget.Host h) {
            super(c, "quote", h, 3_600_000);
            LinearLayout col = column(c);
            quote = text(c, 13, 500, Ui.INK);
            quote.setSingleLine(false);
            quote.setMaxLines(3);
            quote.setLineSpacing(Widget.wd(1.5f), 1f);
            who = text(c, 11, 500, Ui.INK_MUTE);
            who.setPadding(0, Widget.wd(4), 0, 0);
            col.addView(quote);
            col.addView(who);
            content.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        }

        @Override void bind() {
            Calendar now = Calendar.getInstance();
            int i = (now.get(Calendar.YEAR) * 366 + now.get(Calendar.DAY_OF_YEAR)) % QUOTES.length;
            quote.setText("“" + QUOTES[i][0] + "”");
            quote.setTextSize(QUOTES[i][0].length() > 60 ? 12 : 13);
            who.setText(QUOTES[i][1]);
        }
    }

    // ---------------------------------------------------------------- 12 screen time

    static final class ScreenTimeW extends Ticking {
        private final TextView big, top;
        private String bigText = "—", topText = "Working it out";

        ScreenTimeW(Context c, Widget.Host h) {
            super(c, "screentime", h, 5 * 60_000);
            LinearLayout col = column(c);
            TextView caption = text(c, 11, 500, Ui.INK_MUTE);
            caption.setText("Screen time today");
            big = text(c, 24, 300, Ui.INK);
            big.setPadding(0, Widget.wd(2), 0, Widget.wd(2));
            top = text(c, 11, 500, Ui.INK_SOFT);
            col.addView(caption);
            col.addView(big);
            col.addView(top);
            content.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override void bind() {
            big.setText(bigText);
            top.setText(topText);
            final Context c = getContext().getApplicationContext();
            Store.BG.execute(() -> {
                String[] r = compute(c);
                post(() -> {
                    bigText = r[0];
                    topText = r[1];
                    big.setText(bigText);
                    top.setText(topText);
                });
            });
        }

        private static String[] compute(Context c) {
            try {
                UsageStatsManager um = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
                Calendar start = Calendar.getInstance();
                start.set(Calendar.HOUR_OF_DAY, 0);
                start.set(Calendar.MINUTE, 0);
                start.set(Calendar.SECOND, 0);
                long now = System.currentTimeMillis();
                // Count from the app open and close events since midnight (Android's daily totals
                // don't start at midnight).
                UsageEvents ev = um.queryEvents(start.getTimeInMillis(), now);
                if (ev == null) return new String[]{"—", "Needs usage access"};
                Map<String, Long> open = new HashMap<>(), time = new HashMap<>();
                UsageEvents.Event e = new UsageEvents.Event();
                while (ev.hasNextEvent()) {
                    ev.getNextEvent(e);
                    int t = e.getEventType();
                    String p = e.getPackageName();
                    if (t == UsageEvents.Event.ACTIVITY_RESUMED) {
                        if (!open.containsKey(p)) open.put(p, e.getTimeStamp());
                    } else if (t == UsageEvents.Event.ACTIVITY_PAUSED || t == UsageEvents.Event.ACTIVITY_STOPPED) {
                        Long s0 = open.remove(p);
                        if (s0 != null) time.put(p, (time.containsKey(p) ? time.get(p) : 0L) + e.getTimeStamp() - s0);
                    } else if (t == UsageEvents.Event.SCREEN_NON_INTERACTIVE || t == UsageEvents.Event.DEVICE_SHUTDOWN) {
                        for (Map.Entry<String, Long> o : open.entrySet()) {
                            String k = o.getKey();
                            time.put(k, (time.containsKey(k) ? time.get(k) : 0L) + e.getTimeStamp() - o.getValue());
                        }
                        open.clear();
                    }
                }
                for (Map.Entry<String, Long> o : open.entrySet()) {
                    String k = o.getKey();
                    time.put(k, (time.containsKey(k) ? time.get(k) : 0L) + now - o.getValue());
                }
                PackageManager pm = c.getPackageManager();
                final List<Map.Entry<String, Long>> list = new ArrayList<>();
                long total = 0;
                for (Map.Entry<String, Long> en : time.entrySet()) {
                    String p = en.getKey();
                    if (p.equals(c.getPackageName()) || p.startsWith("com.android") || p.startsWith("android")
                            || p.startsWith("com.tcl.") && !p.equals("com.tcl.tv")) continue;
                    if (pm.getLeanbackLaunchIntentForPackage(p) == null && pm.getLaunchIntentForPackage(p) == null && !p.equals("com.tcl.tv")) continue;
                    if (en.getValue() < 60_000) continue;
                    list.add(en);
                    total += en.getValue();
                }
                Collections.sort(list, (a, b) -> Long.compare(b.getValue(), a.getValue()));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(2, list.size()); i++) {
                    String p = list.get(i).getKey();
                    String label;
                    try {
                        label = p.equals("com.tcl.tv") ? "TV inputs" : pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString();
                    } catch (Exception notFound) {
                        label = p;
                    }
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(label).append(' ').append(duration(list.get(i).getValue()));
                }
                return new String[]{total < 60_000 ? "0 m" : duration(total), sb.length() == 0 ? "Nothing watched yet" : sb.toString()};
            } catch (Exception e) {
                return new String[]{"—", "Not available"};
            }
        }
    }
}
