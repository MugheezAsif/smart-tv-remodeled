package com.custom.home;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.Calendar;
import java.util.TimeZone;

/** Sunrise, sunset and moon phase worked out on the TV, plus the weather and moon icons. */
final class Sky {
    private Sky() {}

    // ---------------------------------------------------------------- sun

    /**
     * Minutes after local midnight of sunrise [0] and sunset [1] for the given day, or -1 when
     * the sun doesn't rise or set (polar day or night). NOAA's simplified algorithm, within ~2 min.
     */
    static int[] sunTimes(Calendar day, double lat, double lon) {
        int n = day.get(Calendar.DAY_OF_YEAR);
        TimeZone tz = day.getTimeZone();
        double offset = tz.getOffset(day.getTimeInMillis()) / 3_600_000.0;
        return new int[]{sunEvent(n, lat, lon, offset, true), sunEvent(n, lat, lon, offset, false)};
    }

    private static int sunEvent(int n, double lat, double lon, double offset, boolean rise) {
        double lngHour = lon / 15.0;
        double t = n + ((rise ? 6 : 18) - lngHour) / 24.0;
        double m = 0.9856 * t - 3.289;
        double l = norm(m + 1.916 * sin(m) + 0.020 * sin(2 * m) + 282.634, 360);
        double ra = norm(Math.toDegrees(Math.atan(0.91764 * tan(l))), 360);
        ra += Math.floor(l / 90) * 90 - Math.floor(ra / 90) * 90;
        ra /= 15.0;
        double sinDec = 0.39782 * sin(l);
        double cosDec = Math.cos(Math.asin(sinDec));
        double cosH = (cos(90.833) - sinDec * sin(lat)) / (cosDec * cos(lat));
        if (cosH > 1 || cosH < -1) return -1;
        double h = rise ? 360 - Math.toDegrees(Math.acos(cosH)) : Math.toDegrees(Math.acos(cosH));
        h /= 15.0;
        double tt = h + ra - 0.06571 * t - 6.622;
        double local = norm(tt - lngHour + offset, 24);
        return (int) Math.round(local * 60);
    }

    private static double sin(double d) { return Math.sin(Math.toRadians(d)); }
    private static double cos(double d) { return Math.cos(Math.toRadians(d)); }
    private static double tan(double d) { return Math.tan(Math.toRadians(d)); }
    private static double norm(double v, double m) { v %= m; return v < 0 ? v + m : v; }

    static String hm(int minutes, boolean is24) {
        if (minutes < 0) return "—";
        int h = minutes / 60 % 24, m = minutes % 60;
        if (is24) return String.format(java.util.Locale.ROOT, "%d:%02d", h, m);
        int hh = h % 12 == 0 ? 12 : h % 12;
        return String.format(java.util.Locale.ROOT, "%d:%02d %s", hh, m, h < 12 ? "am" : "pm");
    }

    // ---------------------------------------------------------------- moon

    static final double SYNODIC = 29.530588853;

    /** Moon age in days (0 = new moon). */
    static double moonAge(long millis) {
        double days = (millis - 947182440000L) / 86_400_000.0;   // new moon of 6 Jan 2000, 18:14 UTC
        return norm(days, SYNODIC);
    }

    static double illumination(double age) {
        return (1 - Math.cos(2 * Math.PI * age / SYNODIC)) / 2;
    }

    static String phaseName(double age) {
        String[] names = {"New moon", "Waxing crescent", "First quarter", "Waxing gibbous", "Full moon",
                "Waning gibbous", "Last quarter", "Waning crescent", "New moon"};
        return names[(int) Math.floor((age / SYNODIC) * 8 + 0.5) % 9];
    }

    /** The moon as it looks tonight: lit part bright, the rest faint. */
    static void drawMoon(Canvas c, float cx, float cy, float r, double age, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x2EFFFFFF);
        c.drawCircle(cx, cy, r, p);
        double f = age / SYNODIC;
        boolean waxing = f < 0.5;
        double k = Math.cos(2 * Math.PI * f);       // 1 new, -1 full
        float rx = (float) Math.abs(k) * r;
        boolean gibbous = k < 0;
        Path path = new Path();
        RectF disc = new RectF(cx - r, cy - r, cx + r, cy + r);
        RectF ell = new RectF(cx - rx, cy - r, cx + rx, cy + r);
        path.arcTo(disc, -90, 180);                 // lit limb on the right
        path.arcTo(ell, 90, gibbous ? 180 : -180);  // terminator back to the top
        path.close();
        c.save();
        if (!waxing) c.scale(-1, 1, cx, cy);
        p.setColor(0xFFF4EEDC);
        c.drawPath(path, p);
        c.restore();
    }

    // ---------------------------------------------------------------- weather icons

    static final int SUN = 0, MOON = 1, PARTLY = 2, CLOUD = 3, FOG = 4, RAIN = 5, SNOW = 6, STORM = 7;

    static int iconFor(int code, boolean day) {
        if (code == 0 || code == 1) return day ? SUN : MOON;
        if (code == 2) return PARTLY;
        if (code == 3) return CLOUD;
        if (code == 45 || code == 48) return FOG;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return SNOW;
        if (code >= 95) return STORM;
        if (code >= 51) return RAIN;
        return CLOUD;
    }

    /** Draws a weather icon filling an s x s box at (x, y). */
    static void drawWeather(Canvas c, int kind, float x, float y, float s, Paint p) {
        p.setStyle(Paint.Style.FILL);
        switch (kind) {
            case SUN: sun(c, x + s * 0.5f, y + s * 0.5f, s * 0.22f, p); break;
            case MOON: crescent(c, x + s * 0.5f, y + s * 0.5f, s * 0.3f, p); break;
            case PARTLY:
                sun(c, x + s * 0.36f, y + s * 0.36f, s * 0.16f, p);
                cloud(c, x + s * 0.12f, y + s * 0.3f, s * 0.82f, 0xF2FFFFFF, p);
                break;
            case FOG:
                p.setColor(0xCCFFFFFF);
                for (int i = 0; i < 4; i++) {
                    float yy = y + s * (0.3f + i * 0.13f);
                    float inset = (i % 2) * s * 0.08f;
                    c.drawRoundRect(x + s * 0.15f + inset, yy, x + s * 0.85f - inset, yy + s * 0.06f, s * 0.03f, s * 0.03f, p);
                }
                break;
            case RAIN:
            case SNOW:
            case STORM:
                cloud(c, x + s * 0.08f, y + s * 0.08f, s * 0.84f, 0xF2FFFFFF, p);
                if (kind == RAIN) {
                    p.setColor(0xFF7CC4FF);
                    for (int i = 0; i < 3; i++) {
                        float xx = x + s * (0.32f + i * 0.18f), yy = y + s * 0.68f;
                        c.drawRoundRect(xx, yy, xx + s * 0.05f, yy + s * 0.18f, s * 0.03f, s * 0.03f, p);
                    }
                } else if (kind == SNOW) {
                    p.setColor(0xFFFFFFFF);
                    for (int i = 0; i < 3; i++) c.drawCircle(x + s * (0.33f + i * 0.17f), y + s * (0.76f + (i % 2) * 0.08f), s * 0.04f, p);
                } else {
                    p.setColor(0xFFFFD34D);
                    Path b = new Path();
                    b.moveTo(x + s * 0.52f, y + s * 0.58f);
                    b.lineTo(x + s * 0.38f, y + s * 0.8f);
                    b.lineTo(x + s * 0.5f, y + s * 0.8f);
                    b.lineTo(x + s * 0.44f, y + s * 0.98f);
                    b.lineTo(x + s * 0.64f, y + s * 0.72f);
                    b.lineTo(x + s * 0.52f, y + s * 0.72f);
                    b.close();
                    c.drawPath(b, p);
                }
                break;
            default:
                cloud(c, x + s * 0.2f, y + s * 0.14f, s * 0.7f, 0x99C9D1DC, p);
                cloud(c, x + s * 0.04f, y + s * 0.26f, s * 0.84f, 0xF2FFFFFF, p);
        }
    }

    private static void sun(Canvas c, float cx, float cy, float r, Paint p) {
        p.setColor(0x40FFC94D);
        c.drawCircle(cx, cy, r * 1.55f, p);
        p.setColor(0xFFFFC94D);
        c.drawCircle(cx, cy, r, p);
    }

    private static void crescent(Canvas c, float cx, float cy, float r, Paint p) {
        Path a = new Path();
        a.addCircle(cx, cy, r, Path.Direction.CW);
        Path b = new Path();
        b.addCircle(cx + r * 0.55f, cy - r * 0.35f, r * 0.85f, Path.Direction.CW);
        a.op(b, Path.Op.DIFFERENCE);
        p.setColor(0xFFF4EEDC);
        c.drawPath(a, p);
    }

    /** A soft cloud in a w-wide box. */
    private static void cloud(Canvas c, float x, float y, float w, int color, Paint p) {
        p.setColor(color);
        Path path = new Path();
        path.addCircle(x + w * 0.34f, y + w * 0.5f, w * 0.2f, Path.Direction.CW);
        path.addCircle(x + w * 0.58f, y + w * 0.4f, w * 0.25f, Path.Direction.CW);
        path.addCircle(x + w * 0.78f, y + w * 0.55f, w * 0.16f, Path.Direction.CW);
        path.addRoundRect(new RectF(x + w * 0.14f, y + w * 0.5f, x + w * 0.94f, y + w * 0.71f), w * 0.1f, w * 0.1f, Path.Direction.CW);
        c.drawPath(path, p);
    }
}
