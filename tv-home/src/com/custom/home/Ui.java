package com.custom.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/** Design tokens: sizes, colours and the Inter typeface. */
final class Ui {
    private Ui() {}

    static float density = 2f;

    // Debug switches for performance tests (am start --ez off_<name> true).
    static boolean shadows = true, glow = true, glass = true, sheen = true, textShadow = true, scrims = true;
    /** Customisation: 0 frosted, 1 clear, 2 solid glass; text scale; reduced motion. */
    static int glassMode;   // 0 frosted, 1 clear, 2 solid, 3 liquid glass, 4 Abstract 3D

    /** A see-through glass style (Frosted, Clear or Liquid), rather than a solid one. */
    static boolean isGlass() { return glassMode == 0 || glassMode == 1 || glassMode == 3; }
    static float textScale = 1f;
    static boolean reduceMotion;
    private static final Map<String, Typeface> FONTS = new HashMap<>();

    // Colours
    static final int BASE = 0xFF07080C;
    static final int INK = 0xFFFFFFFF;
    static final int INK_SOFT = 0xD9FFFFFF;   // 85%
    static final int INK_MUTE = 0xA6FFFFFF;   // 65%
    static final int INK_FAINT = 0x8CFFFFFF;  // 55%

    // Spacing: 5% safe area on a 960 x 540 dp screen.
    static final int SAFE_X = 64;
    static final int SAFE_Y = 36;
    /** Left edge of all content: 5 % of the screen width, as in the design mockup. */
    static final int CONTENT_X = 48;

    static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
    }

    static int dp(float v) {
        return Math.round(v * density);
    }

    /**
     * Inter at any weight, from the bundled variable font. Large text uses the display
     * optical size. Falls back to the system font if the file can't be read.
     */
    static Typeface inter(Context c, int weight, boolean display) {
        String key = weight + (display ? "d" : "t");
        Typeface t = FONTS.get(key);
        if (t != null) return t;
        try {
            t = new Typeface.Builder(c.getAssets(), "fonts/Inter.ttf")
                    .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + (display ? 32 : 14))
                    .setWeight(weight)
                    .build();
        } catch (Throwable e) {
            t = null;
        }
        if (t == null) t = Typeface.create("sans-serif", weight >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        FONTS.put(key, t);
        return t;
    }

    static void text(TextView t, float sp, int weight, int color) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * textScale);
        t.setTypeface(inter(t.getContext(), weight, sp >= 28));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    static int darken(int c, float f) {
        return Color.rgb(Math.round(Color.red(c) * f), Math.round(Color.green(c) * f),
                Math.round(Color.blue(c) * f));
    }

    /** Push a colour towards something saturated enough to glow, but not neon. */
    static int vivid(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.max(hsv[1], 0.5f);
        hsv[2] = Math.min(Math.max(hsv[2], 0.55f), 0.9f);
        return Color.HSVToColor(hsv);
    }
}
