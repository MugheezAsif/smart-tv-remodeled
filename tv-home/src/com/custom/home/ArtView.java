package com.custom.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Random;

/**
 * Art mode: one photo filling the screen, a large quiet clock and up to two small widgets.
 * Used both as a page you open from the menu and as the TV's screensaver.
 *
 * Built for a screen that is left on for hours: between photos nothing moves, so the TV draws
 * no frames at all. The darkening behind the text and the late-night warmth are painted into
 * the photo once when it loads, never per frame. The text block moves a little with every photo
 * so nothing stays in one place for long.
 */
public class ArtView extends FrameLayout {

    private final WallpaperView photo;
    private final LinearLayout info;
    private final TextClock clock;
    private final TextView date, credit;
    private final LinearLayout cards;
    private final Random rnd = new Random();
    private boolean night;
    private boolean running;

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            boolean n = isNight();
            if (n != night) {
                night = n;
                tint();
                photo.showNext(false);   // the next photo is painted with the new warmth
            }
            refreshCards();
            postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 200);
        }
    };

    public ArtView(Context c) {
        super(c);
        Ui.init(c);
        setBackgroundColor(0xFF000000);
        night = isNight();

        photo = new WallpaperView(c);
        photo.shade = this::shade;
        addView(photo, new LayoutParams(-1, -1));

        // Bottom left: the clock and date.
        info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        clock = new TextClock(c);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        Ui.text(clock, 112, 200, Ui.INK);
        clock.setLetterSpacing(-0.035f);
        clock.setShadowLayer(Ui.dp(18), 0, Ui.dp(2), 0x66000000);
        info.addView(clock);
        date = new TextClock(c);
        ((TextClock) date).setFormat12Hour("EEEE d MMMM");
        ((TextClock) date).setFormat24Hour("EEEE d MMMM");
        Ui.text(date, 20, 400, Ui.INK_SOFT);
        date.setPadding(Ui.dp(6), 0, 0, 0);
        date.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x80000000);
        info.addView(date);
        LayoutParams ilp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        ilp.leftMargin = Ui.dp(72);
        ilp.bottomMargin = Ui.dp(56);
        addView(info, ilp);

        // Bottom right: up to two small widgets, text only (no glass to redraw).
        cards = new LinearLayout(c);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setGravity(Gravity.BOTTOM);
        LayoutParams clp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        clp.rightMargin = Ui.dp(72);
        clp.bottomMargin = Ui.dp(64);
        addView(cards, clp);

        credit = new TextView(c);
        Ui.text(credit, 10, 500, 0x80FFFFFF);
        credit.setShadowLayer(Ui.dp(4), 0, 0, 0x80000000);
        LayoutParams rlp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        rlp.topMargin = Ui.dp(28);
        rlp.rightMargin = Ui.dp(40);
        addView(credit, rlp);

        // Shadowed text is drawn once into GPU layers, not every frame.
        info.setLayerType(LAYER_TYPE_HARDWARE, null);
        cards.setLayerType(LAYER_TYPE_HARDWARE, null);

        photo.setListener((blur, p) -> {
            credit.setText(p == null || p.author.isEmpty() ? "" : "Photo · " + p.author);
            nudge();
        });
        tint();
        refreshCards();
    }

    /** Start showing photos. Safe to call more than once. */
    void start() {
        if (running) return;
        running = true;
        Ui.reduceMotion = Prefs.is(getContext(), Prefs.MOTION, "reduced");
        photo.configure(Prefs.get(getContext(), Prefs.ART_SET),
                Long.parseLong(Prefs.get(getContext(), Prefs.ART_EVERY)) * 1000L, true, null);
        photo.start();
        removeCallbacks(minute);
        post(minute);
    }

    /** Show the next photo now. */
    void next() {
        photo.showNext(false);
    }

    void stop() {
        running = false;
        removeCallbacks(minute);
        photo.stop();
    }

    void release() {
        stop();
        photo.shutdown();
    }

    // ---------------------------------------------------------------- night

    /** Late at night: from three hours after sunset (at the latest 22:00) until 6:00. */
    /** Test switch: show the late-night look now (set from ArtActivity's "night" extra). */
    static boolean forceNight;

    boolean isNight() {
        if (forceNight) return true;
        if (!Prefs.is(getContext(), Prefs.ART_NIGHT, "warm")) return false;   // full brightness all night
        Calendar now = Calendar.getInstance();
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        Store.City city = Store.city(getContext());
        int start = 22 * 60;
        int[] sun = Sky.sunTimes(now, city.lat, city.lon);
        if (sun[1] > 0) start = Math.min(start, sun[1] + 180);
        return m >= start || m < 6 * 60;
    }

    /** Text goes from white to a dim amber at night: no bright white anywhere. */
    private void tint() {
        int ink = night ? 0xB3F0C890 : Ui.INK, soft = night ? 0x8CF0C890 : Ui.INK_SOFT;
        clock.setTextColor(ink);
        date.setTextColor(soft);
        credit.setVisibility(night ? GONE : VISIBLE);
        for (int i = 0; i < cards.getChildCount(); i++) tintTree(cards.getChildAt(i), ink, soft);
    }

    private static void tintTree(View v, int ink, int soft) {
        if (v instanceof TextView) ((TextView) v).setTextColor("soft".equals(v.getTag()) ? soft : ink);
        if (v instanceof Widget.Draw) {
            boolean warm = ink != Ui.INK;
            v.setAlpha(warm ? 0.7f : 1f);
            if (warm) {
                android.graphics.ColorMatrix m = new android.graphics.ColorMatrix(new float[]{
                        0.94f, 0, 0, 0, 0,  0, 0.78f, 0, 0, 0,  0, 0, 0.56f, 0, 0,  0, 0, 0, 1, 0});
                Paint p = new Paint();
                p.setColorFilter(new android.graphics.ColorMatrixColorFilter(m));
                v.setLayerType(LAYER_TYPE_HARDWARE, p);
            } else {
                v.setLayerType(LAYER_TYPE_NONE, null);
            }
        }
        if (v instanceof LinearLayout) {
            LinearLayout l = (LinearLayout) v;
            for (int i = 0; i < l.getChildCount(); i++) tintTree(l.getChildAt(i), ink, soft);
        }
    }

    /** Painted into each photo once: a soft darkening behind the text, and the night warmth. */
    private void shade(Canvas c, int w, int h) {
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, h * 0.55f, 0, h, 0x00000000, 0x8C000000, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.55f, w, h, p);
        if (night) {
            p.setShader(null);
            p.setColor(0x70140A02);   // dim to about 55% and pull towards amber
            c.drawRect(0, 0, w, h, p);
            p.setColor(0xFFFFC890);   // multiply: keeps reds, cuts blue light
            p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY));
            c.drawRect(0, 0, w, h, p);
        }
    }

    /** Move the text a few pixels with each new photo, so nothing sits in one place for hours. */
    private void nudge() {
        float dx = (rnd.nextFloat() - 0.5f) * Ui.dp(24), dy = (rnd.nextFloat() - 0.5f) * Ui.dp(14);
        info.setTranslationX(dx);
        info.setTranslationY(dy);
        cards.setTranslationX(-dx);
        cards.setTranslationY(dy);
    }

    // ---------------------------------------------------------------- widgets

    private void refreshCards() {
        cards.removeAllViews();
        String which = Prefs.get(getContext(), Prefs.ART_WIDGETS);
        if (which.contains("weather")) {
            View w = weatherCard();
            if (w != null) cards.addView(w);
        }
        if (which.contains("sky")) {
            View s = skyCard();
            if (cards.getChildCount() > 0) ((LinearLayout.LayoutParams) s.getLayoutParams()).leftMargin = Ui.dp(40);
            cards.addView(s);
        }
        tint();
    }

    private View weatherCard() {
        Weather.Now n = Weather.cached(getContext());
        if (n == null) return null;
        final int kind = Sky.iconFor(n.code, n.day);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        Widget.Draw icon = new Widget.Draw(getContext(), (cv, w, h, p) -> Sky.drawWeather(cv, kind, 0, 0, Math.min(w, h), p));
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(34), Ui.dp(34)));
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, 0, 0);
        TextView t = new TextView(getContext());
        Ui.text(t, 26, 300, Ui.INK);
        t.setText(Weather.deg(n.temp) + "  " + Weather.describe(n.code));
        t.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x80000000);
        col.addView(t);
        TextView s = new TextView(getContext());
        Ui.text(s, 13, 500, Ui.INK_SOFT);
        s.setTag("soft");
        s.setPadding(0, Ui.dp(4), 0, 0);
        s.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x80000000);
        String hl = n.max.length > 0 ? "H " + Weather.deg(n.max[0]) + "  L " + Weather.deg(n.min[0]) + " · " : "";
        s.setText(hl + Store.city(getContext()).name);
        col.addView(s);
        row.addView(col);
        row.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private View skyCard() {
        final double age = Sky.moonAge(System.currentTimeMillis());
        Store.City city = Store.city(getContext());
        Calendar now = Calendar.getInstance();
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int[] sun = Sky.sunTimes(now, city.lat, city.lon);
        boolean is24 = DateFormat.is24HourFormat(getContext());
        String next;
        if (sun[0] < 0 || sun[1] < 0) next = "";
        else if (m < sun[0]) next = "Sunrise " + Sky.hm(sun[0], is24);
        else if (m < sun[1]) next = "Sunset " + Sky.hm(sun[1], is24);
        else {
            Calendar tomorrow = (Calendar) now.clone();
            tomorrow.add(Calendar.DAY_OF_YEAR, 1);
            next = "Sunrise " + Sky.hm(Sky.sunTimes(tomorrow, city.lat, city.lon)[0], is24);
        }

        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        Widget.Draw moon = new Widget.Draw(getContext(), (cv, w, h, p) -> {
            p.setColor(night ? 0xB3F0C890 : 0xFFF2F2F2);
            Sky.drawMoon(cv, w / 2f, h / 2f, Math.min(w, h) / 2f - 1, age, p);
        });
        row.addView(moon, new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, 0, 0);
        TextView t = new TextView(getContext());
        Ui.text(t, 18, 400, Ui.INK);
        t.setText(Sky.phaseName(age));
        t.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x80000000);
        col.addView(t);
        TextView s = new TextView(getContext());
        Ui.text(s, 13, 500, Ui.INK_SOFT);
        s.setTag("soft");
        s.setPadding(0, Ui.dp(4), 0, 0);
        s.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x80000000);
        s.setText(next);
        col.addView(s);
        row.addView(col);
        row.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return row;
    }
}
