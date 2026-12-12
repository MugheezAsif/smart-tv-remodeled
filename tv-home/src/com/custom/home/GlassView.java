package com.custom.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Frosted glass. Instead of blurring live every frame (too slow for this TV), it shows the
 * matching part of one pre-blurred copy of the wallpaper, plus a tint and a lit top edge.
 * It only redraws when the wallpaper changes.
 */
public class GlassView extends FrameLayout {

    static final int LIGHT = 0, DARK = 1, DEEP = 2;

    private static final List<WeakReference<GlassView>> ALL = new ArrayList<>();
    private static Bitmap source, previous;
    /** Nearly sharp copies of the wallpaper, for Liquid glass. */
    private static Bitmap sharp, previousSharp;
    private static float mix = 1f;
    private static ValueAnimator mixAnim;

    /** New blurred wallpaper: every glass panel crossfades to it. */
    static void setSource(Bitmap b, Bitmap s) {
        if (b == null || b == source) return;
        previous = source;
        source = b;
        previousSharp = sharp;
        sharp = s;
        if (mixAnim != null) mixAnim.cancel();
        mixAnim = ValueAnimator.ofFloat(0f, 1f);
        mixAnim.setDuration(1800);
        mixAnim.addUpdateListener(a -> {
            mix = (Float) a.getAnimatedValue();
            if (mix >= 1f) { previous = null; previousSharp = null; }
            invalidateAll();
        });
        mixAnim.start();
    }

    /** Glass style changed in customisation: repaint every panel. */
    static void refreshAll() { invalidateAll(); }

    private static void invalidateAll() {
        Iterator<WeakReference<GlassView>> it = ALL.iterator();
        while (it.hasNext()) {
            GlassView g = it.next().get();
            if (g == null) it.remove();
            else g.invalidate();
        }
    }

    private final Paint photo = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private final int[] loc = new int[2];
    private BitmapShader shaderA, shaderB;
    private Bitmap shaderABmp, shaderBBmp;
    private final float radius;
    private final int style;
    /** Only draws in Liquid glass (the top bar's pill keeps its own look otherwise). */
    private final boolean liquidOnly;
    private WeakReference<GlassView> self;

    public GlassView(Context c, float radius, int style) { this(c, radius, style, false); }

    public GlassView(Context c, float radius, int style, boolean liquidOnly) {
        super(c);
        this.radius = radius;
        this.style = style;
        this.liquidOnly = liquidOnly;
        setWillNotDraw(false);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(1.35f);
        photo.setColorFilter(new ColorMatrixColorFilter(cm));
        tint.setColor(style == LIGHT ? 0x2EFFFFFF : style == DARK ? 0x73101218 : 0xC40A0C12);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, Ui.density * 0.75f));
        setLayerType(View.LAYER_TYPE_NONE, null);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        self = new WeakReference<>(this);
        ALL.add(self);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ALL.remove(self);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        edge.setShader(new LinearGradient(0, 0, 0, Math.max(1, h), 0x66FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
        meshW = -1;   // rebuild the lens for the new size
        // Diagonal light: bright on the top-left rim, softer on the bottom-right, clear between.
        rim.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xF2FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x26FFFFFF, 0xB3FFFFFF},
                new float[]{0f, 0.28f, 0.5f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        // The faint white wash, strongest at the top-left (20 % -> 8 % -> 3 %).
        int k = style == DEEP ? 2 : 1;
        wash.setShader(new LinearGradient(0, 0, Math.max(1, w), Math.max(1, h),
                new int[]{Ui.withAlpha(0xFFFFFF, 0x26 / k), Ui.withAlpha(0xFFFFFF, 0x0D / k), Ui.withAlpha(0xFFFFFF, 0x05 / k)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        sheen.setShader(new LinearGradient(0, 0, 0, Math.max(1, h * 0.45f), 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
    }

    /** Fading this view applies the opacity to each draw: no off-screen pass needed. */
    @Override
    public boolean hasOverlappingRendering() { return false; }

    @Override
    protected void onDraw(Canvas c) {
        if (Ui.glassMode == 3) { drawLiquid(c); return; }
        if (liquidOnly) return;
        float r = Math.min(radius, getHeight() / 2f);
        rect.set(0, 0, getWidth(), getHeight());
        View root = getRootView();
        int sw = root.getWidth(), sh = root.getHeight();
        if (sw > 0 && sh > 0 && Ui.glass && Ui.glassMode != 2) {
            getLocationInWindow(loc);
            if (previous != null && mix < 1f) drawPhoto(c, previous, false, 255, sw, sh, r);
            if (source != null) drawPhoto(c, source, true, previous != null ? Math.round(mix * 255) : 255, sw, sh, r);
        }
        int base = tint.getColor();
        if (Ui.glassMode == 1) tint.setColor(Ui.withAlpha(base, Math.round((base >>> 24) * 0.45f)));
        else if (Ui.glassMode == 2) tint.setColor(style == LIGHT ? 0xE62A2E38 : 0xF214171E);
        c.drawRoundRect(rect, r, r, tint);
        tint.setColor(base);
        float inset = edge.getStrokeWidth() / 2f;
        rect.inset(inset, inset);
        c.drawRoundRect(rect, r, r, edge);
    }

    private void drawPhoto(Canvas c, Bitmap b, boolean isSource, int alpha, int sw, int sh, float r) {
        BitmapShader s;
        if (isSource) {
            if (shaderABmp != b) { shaderA = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); shaderABmp = b; }
            s = shaderA;
        } else {
            if (shaderBBmp != b) { shaderB = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); shaderBBmp = b; }
            s = shaderB;
        }
        matrix.setScale(sw / (float) b.getWidth(), sh / (float) b.getHeight());
        matrix.postTranslate(-loc[0], -loc[1]);
        s.setLocalMatrix(matrix);
        photo.setShader(s);
        photo.setAlpha(alpha);
        c.drawRoundRect(rect, r, r, photo);
    }

    // ------------------------------------------------------------------ Liquid glass
    //
    // Like Apple's Liquid Glass: the picture behind stays almost sharp and is bent like a lens
    // near the rim (the middle is left undistorted), with a slight colour fringe at the edge,
    // a faint white wash, a thin bright border and diagonal highlights on the rim.
    // The lens is a mesh of triangles computed once per size; drawing it is a single GPU pass
    // (three, added together, for the colour fringe on rounded panels).

    private final Paint lens = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path clip = new android.graphics.Path();
    private int meshW = -1, meshH = -1;
    private float[] verts, texR, texG, texB;
    private short[] tris;
    private BitmapShader lensA, lensB;
    private Bitmap lensABmp, lensBBmp;
    private static ColorMatrixColorFilter full, onlyR, onlyG, onlyB;

    private static ColorMatrixColorFilter channel(int keep) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(1.25f);
        ColorMatrix bright = new ColorMatrix(new float[]{
                1.02f, 0, 0, 0, 2,
                0, 1.02f, 0, 0, 2,
                0, 0, 1.02f, 0, 2,
                0, 0, 0, 1, 0});
        m.postConcat(bright);
        if (keep >= 0) {
            float[] a = m.getArray();
            for (int row = 0; row < 3; row++) if (row != keep) for (int i = 0; i < 5; i++) a[row * 5 + i] = 0;
            m.set(a);
        }
        return new ColorMatrixColorFilter(m);
    }

    /** Signed distance from (x, y) to the rounded rectangle's edge: negative inside. */
    private static float sdf(float x, float y, float w, float h, float r) {
        float qx = Math.abs(x - w / 2f) - (w / 2f - r);
        float qy = Math.abs(y - h / 2f) - (h / 2f - r);
        float ox = Math.max(qx, 0), oy = Math.max(qy, 0);
        return (float) Math.hypot(ox, oy) + Math.min(Math.max(qx, qy), 0) - r;
    }

    /** Points spread so they crowd at both ends, where the lens bends. */
    private static float[] spread(int n, float len) {
        float[] a = new float[n + 1];
        for (int i = 0; i <= n; i++) a[i] = (float) (len * (0.5 - 0.5 * Math.cos(Math.PI * i / n)));
        return a;
    }

    private void buildMesh(int w, int h, float r) {
        meshW = w;
        meshH = h;
        int nx = Math.max(8, Math.min(36, w / Ui.dp(10))), ny = Math.max(6, Math.min(22, h / Ui.dp(10)));
        float[] xs = spread(nx, w), ys = spread(ny, h);
        int count = (nx + 1) * (ny + 1);
        verts = new float[count * 2];
        texR = new float[count * 2];
        texG = new float[count * 2];
        texB = new float[count * 2];
        float band = r > 0 ? Math.min(Math.max(r * 1.15f, Ui.dp(14)), Math.min(w, h) * 0.45f) : Ui.dp(16);
        float push = band * 0.55f;
        int v = 0;
        for (int j = 0; j <= ny; j++) {
            for (int i = 0; i <= nx; i++) {
                float x = xs[i], y = ys[j];
                float d = -sdf(x, y, w, h, r);
                float gx = 0, gy = 0, g = 0;
                if (d < band) {
                    float t = 1f - Math.max(0f, d) / band;
                    g = t * t;
                    gx = sdf(x + 1, y, w, h, r) - sdf(x - 1, y, w, h, r);
                    gy = sdf(x, y + 1, w, h, r) - sdf(x, y - 1, w, h, r);
                    float len = (float) Math.hypot(gx, gy);
                    if (len > 0) { gx /= len; gy /= len; }
                }
                verts[v] = x;
                verts[v + 1] = y;
                // Pull the picture in from the edge: the rim magnifies what is just inside it.
                texR[v] = x - gx * push * g * 0.9f;
                texR[v + 1] = y - gy * push * g * 0.9f;
                texG[v] = x - gx * push * g;
                texG[v + 1] = y - gy * push * g;
                texB[v] = x - gx * push * g * 1.12f;
                texB[v + 1] = y - gy * push * g * 1.12f;
                v += 2;
            }
        }
        tris = new short[nx * ny * 6];
        int t = 0;
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                short a = (short) (j * (nx + 1) + i), b = (short) (a + 1), c = (short) (a + nx + 1), d = (short) (c + 1);
                tris[t++] = a; tris[t++] = b; tris[t++] = c;
                tris[t++] = b; tris[t++] = d; tris[t++] = c;
            }
        }
    }

    private void drawLiquid(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = Math.min(radius, h / 2f);
        rect.set(0, 0, w, h);
        if (meshW != w || meshH != h) buildMesh(w, h, r);
        if (full == null) {
            full = channel(-1);
            onlyR = channel(0);
            onlyG = channel(1);
            onlyB = channel(2);
        }
        clip.reset();
        clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        View root = getRootView();
        int sw = root.getWidth(), sh = root.getHeight();
        Bitmap now = sharp != null ? sharp : source, before = previousSharp != null ? previousSharp : previous;
        boolean fringe = r > 0 && style != DEEP;
        if (sw > 0 && sh > 0 && Ui.glass && now != null) {
            getLocationInWindow(loc);
            if (before != null && mix < 1f) drawLens(c, before, false, 255, sw, sh, fringe);
            drawLens(c, now, true, before != null && mix < 1f ? Math.round(mix * 255) : 255, sw, sh, fringe);
        } else {
            flat.setColor(0xFF1A1E28);
            c.drawRect(rect, flat);
        }
        // Darken enough for white text to read, more for full-screen pages.
        flat.setColor(style == DEEP ? 0x9E080A10 : style == DARK ? 0x40000000 : 0x0A000000);
        c.drawRect(rect, flat);
        c.drawRect(rect, wash);
        c.drawRect(rect, sheen);
        c.restore();

        // Rim: thin 30 % border, then the diagonal highlight with a soft inner glow.
        float dp = Ui.density;
        flat.setStyle(Paint.Style.STROKE);
        flat.setStrokeWidth(Math.max(1f, dp * 0.5f));
        flat.setColor(0x4DFFFFFF);
        RectF e = new RectF(rect);
        e.inset(flat.getStrokeWidth() / 2f, flat.getStrokeWidth() / 2f);
        c.drawRoundRect(e, r, r, flat);
        flat.setStyle(Paint.Style.FILL);
        rim.setStyle(Paint.Style.STROKE);
        float[] insets = {0.75f, 2f, 3.5f, 5f};
        int[] alphas = {255, 60, 30, 12};
        float[] widths = {1.25f, 1.5f, 1.5f, 1.5f};
        for (int i = 0; i < insets.length; i++) {
            rim.setStrokeWidth(widths[i] * dp);
            rim.setAlpha(style == DEEP ? alphas[i] / 2 : alphas[i]);
            e.set(rect);
            e.inset(insets[i] * dp, insets[i] * dp);
            float rr = Math.max(0, r - insets[i] * dp);
            c.drawRoundRect(e, rr, rr, rim);
        }
        rim.setAlpha(255);
    }

    private void drawLens(Canvas c, Bitmap b, boolean isNow, int alpha, int sw, int sh, boolean fringe) {
        BitmapShader s;
        if (isNow) {
            if (lensABmp != b) { lensA = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); lensABmp = b; }
            s = lensA;
        } else {
            if (lensBBmp != b) { lensB = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); lensBBmp = b; }
            s = lensB;
        }
        matrix.setScale(sw / (float) b.getWidth(), sh / (float) b.getHeight());
        matrix.postTranslate(-loc[0], -loc[1]);
        s.setLocalMatrix(matrix);
        lens.setShader(s);
        lens.setBlendMode(null);
        if (!fringe) {
            lens.setColorFilter(full);
            lens.setAlpha(alpha);
            mesh(c, texG);
            return;
        }
        // Red, green and blue bent by slightly different amounts and added back together.
        int layer = c.saveLayerAlpha(rect, alpha);
        lens.setAlpha(255);
        lens.setColorFilter(onlyR);
        mesh(c, texR);
        lens.setBlendMode(android.graphics.BlendMode.PLUS);
        lens.setColorFilter(onlyG);
        mesh(c, texG);
        lens.setColorFilter(onlyB);
        mesh(c, texB);
        lens.setBlendMode(null);
        c.restoreToCount(layer);
    }

    private void mesh(Canvas c, float[] tex) {
        c.drawVertices(Canvas.VertexMode.TRIANGLES, verts.length, verts, 0, tex, 0, null, 0, tris, 0, tris.length, lens);
    }
}
