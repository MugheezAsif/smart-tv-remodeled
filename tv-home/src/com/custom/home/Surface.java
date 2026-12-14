package com.custom.home;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * The background of small surfaces (pills, chips, buttons, tiles) in the style chosen under
 * Look and sound: Frosted, Clear and Liquid glass are see-through with a lit edge, Solid is a
 * dark opaque panel, Abstract 3D is raised with a lit top and shaded bottom. It reads the style
 * each time it draws, so changing the style changes every surface at once (see {@link #refreshAll}).
 * Cheap: one or two rounded rectangles, no off-screen pass.
 */
final class Surface extends Drawable {

    private static final List<WeakReference<Surface>> ALL = new ArrayList<>();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float radius;
    /** A stronger fill, for surfaces that stand alone over the wallpaper rather than on a panel. */
    private final boolean standalone;
    private int mode = -1, shaderH = -1, alpha = 255;
    /** Focused: drawn plain white, as focus looks everywhere in Home. */
    private boolean lit;

    Surface(float radius, boolean standalone) {
        this.radius = radius;
        this.standalone = standalone;
        line.setStyle(Paint.Style.STROKE);
        synchronized (ALL) { ALL.add(new WeakReference<>(this)); }
    }

    void setLit(boolean on) {
        if (lit == on) return;
        lit = on;
        invalidateSelf();
    }

    /** The style changed: every surface redraws in the new one. */
    static void refreshAll() {
        synchronized (ALL) {
            for (int i = ALL.size() - 1; i >= 0; i--) {
                Surface s = ALL.get(i).get();
                if (s == null) { ALL.remove(i); continue; }
                s.mode = -1;
                s.invalidateSelf();
            }
        }
    }

    @Override
    public void draw(Canvas c) {
        r.set(getBounds());
        if (r.isEmpty()) return;
        float rad = Math.min(radius, r.height() / 2f);
        int m = Ui.glassMode, h = Math.round(r.height());
        if (m != mode || h != shaderH) { setUp(m, h); mode = m; shaderH = h; }
        if (lit) {
            fill.setShader(null);
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha(alpha);
            c.drawRoundRect(r, rad, rad, fill);
            setUp(m, h);   // the fill again for when focus leaves
            return;
        }
        fill.setAlpha(Math.round(baseAlpha * alpha / 255f));
        c.drawRoundRect(r, rad, rad, fill);
        float w = line.getStrokeWidth();
        if (m == 4) {
            // Raised: a lit top edge and a shaded lower edge.
            line.setColor(0x59FFFFFF);
            c.drawLine(r.left + rad, r.top + w / 2f, r.right - rad, r.top + w / 2f, line);
            line.setColor(0x59000000);
            c.drawLine(r.left + rad, r.bottom - w / 2f, r.right - rad, r.bottom - w / 2f, line);
        } else {
            r.inset(w / 2f, w / 2f);
            c.drawRoundRect(r, rad - w / 2f, rad - w / 2f, line);
        }
    }

    private int baseAlpha;

    private void setUp(int m, int h) {
        fill.setShader(null);
        line.setStrokeWidth(Math.max(1f, Ui.density * (m == 4 ? 1.1f : 0.6f)));
        switch (m) {
            case 1:   // Clear
                fill.setColor(standalone ? 0x1FFFFFFF : 0x14FFFFFF);
                line.setColor(0x40FFFFFF);
                break;
            case 2:   // Solid
                fill.setColor(standalone ? 0xF2232633 : 0xFF2E3242);
                line.setColor(0x1AFFFFFF);
                break;
            case 3:   // Liquid glass
                fill.setColor(standalone ? 0x1FFFFFFF : 0x17FFFFFF);
                line.setColor(0x80FFFFFF);
                break;
            case 4:   // Abstract 3D
                fill.setColor(0xFFFFFFFF);
                fill.setShader(new LinearGradient(0, getBounds().top, 0, getBounds().top + Math.max(1, h),
                        standalone ? 0xFF4A5068 : 0xFF444A62, standalone ? 0xFF1B1E2C : 0xFF262A3C, Shader.TileMode.CLAMP));
                break;
            default:  // Frosted
                fill.setColor(standalone ? 0x40D8DEE8 : 0x26FFFFFF);
                line.setColor(0x4DFFFFFF);
        }
        baseAlpha = fill.getAlpha();
    }

    @Override public void setAlpha(int a) { if (a != alpha) { alpha = a; invalidateSelf(); } }
    @Override public int getAlpha() { return alpha; }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Redraw every view in a tree (after a style change, for views that paint the style themselves). */
    static void invalidateTree(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) invalidateTree(g.getChildAt(i));
        }
    }
}
