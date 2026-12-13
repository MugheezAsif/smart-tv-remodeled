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
        if (Ui.glassMode == 4) { drawSolid3d(c); return; }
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

    // ------------------------------------------------------------------ Abstract 3D
    //
    // Solid, raised panels: a soft top-to-bottom gradient, a lit bevel on the top edge, a shaded
    // lower edge and a faint glow from the top, like lit matte plastic.

    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), bevel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.graphics.Path topEdge, lowEdge;
    private int solidW = -1, solidH = -1;

    private void drawSolid3d(Canvas c) {
        if (liquidOnly) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = Math.min(radius, h / 2f);
        rect.set(0, 0, w, h);
        if (solidW != w || solidH != h) {
            solidW = w;
            solidH = h;
            boolean deep = style == DEEP;
            int top = deep ? 0xF5222637 : style == LIGHT ? 0xFF4A5068 : 0xFF363B52;
            int bottom = deep ? 0xF5121420 : style == LIGHT ? 0xFF2C3044 : 0xFF1B1E2C;
            body.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
            float o = Math.max(1.5f, Ui.density * 1.2f);
            android.graphics.Path a = new android.graphics.Path(), b = new android.graphics.Path();
            a.addRoundRect(new RectF(0, 0, w, h), r, r, android.graphics.Path.Direction.CW);
            b.addRoundRect(new RectF(0, o, w, h + o), r, r, android.graphics.Path.Direction.CW);
            a.op(b, android.graphics.Path.Op.DIFFERENCE);
            topEdge = a;
            android.graphics.Path a2 = new android.graphics.Path(), b2 = new android.graphics.Path();
            a2.addRoundRect(new RectF(0, 0, w, h), r, r, android.graphics.Path.Direction.CW);
            b2.addRoundRect(new RectF(0, -o * 1.6f, w, h - o * 1.6f), r, r, android.graphics.Path.Direction.CW);
            a2.op(b2, android.graphics.Path.Op.DIFFERENCE);
            lowEdge = a2;
        }
        c.drawRoundRect(rect, r, r, body);
        // Light falling on the upper part of the surface.
        flat.setShader(new android.graphics.RadialGradient(w * 0.3f, -h * 0.2f, Math.max(w, h) * 0.9f,
                0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        flat.setColor(0xFFFFFFFF);
        c.drawRoundRect(rect, r, r, flat);
        flat.setShader(null);
        bevel.setStyle(Paint.Style.FILL);
        bevel.setColor(0x59FFFFFF);
        c.drawPath(topEdge, bevel);
        bevel.setColor(0x73000000);
        c.drawPath(lowEdge, bevel);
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
        m.setSaturation(1.08f);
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

    // Smooth 2D gradient noise in about -0.7..0.7, like SVG's fractalNoise.
    private static final int[] PERM = new int[512];
    static {
        int[] p = new int[256];
        for (int i = 0; i < 256; i++) p[i] = i;
        java.util.Random rnd = new java.util.Random(92);   // the example's seed
        for (int i = 255; i > 0; i--) { int k = rnd.nextInt(i + 1); int t = p[i]; p[i] = p[k]; p[k] = t; }
        for (int i = 0; i < 512; i++) PERM[i] = p[i & 255];
    }

    private static float grad(int h, float x, float y) {
        switch (h & 7) {
            case 0: return x + y; case 1: return x - y; case 2: return -x + y; case 3: return -x - y;
            case 4: return x; case 5: return -x; case 6: return y; default: return -y;
        }
    }

    private static float noise(float x, float y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float xf = x - xi, yf = y - yi;
        xi &= 255; yi &= 255;
        float u = xf * xf * xf * (xf * (xf * 6 - 15) + 10), v = yf * yf * yf * (yf * (yf * 6 - 15) + 10);
        int aa = PERM[PERM[xi] + yi], ab = PERM[PERM[xi] + yi + 1], ba = PERM[PERM[xi + 1] + yi], bb = PERM[PERM[xi + 1] + yi + 1];
        float x1 = grad(aa, xf, yf) + u * (grad(ba, xf - 1, yf) - grad(aa, xf, yf));
        float x2 = grad(ab, xf, yf - 1) + u * (grad(bb, xf - 1, yf - 1) - grad(ab, xf, yf - 1));
        return (x1 + v * (x2 - x1)) * 0.7f;
    }

    /** Two octaves, as in the example (baseFrequency 0.008, numOctaves 2). */
    private static float fractal(float x, float y) {
        return noise(x, y) + 0.5f * noise(x * 2 + 17.3f, y * 2 + 5.1f);
    }

    /** Grid lines every ~12 dp, plus extra ones crowded near both edges where the rim bends. */
    private static float[] lines(float len, float band) {
        java.util.TreeSet<Float> set = new java.util.TreeSet<>();
        float step = Ui.dp(12);
        int n = Math.max(2, Math.min(90, Math.round(len / step)));
        for (int i = 0; i <= n; i++) set.add(len * i / n);
        float[] near = {0.04f, 0.1f, 0.18f, 0.28f, 0.4f, 0.55f, 0.75f, 1f};
        for (float f : near) {
            float d = band * f;
            if (d < len / 2f) { set.add(d); set.add(len - d); }
        }
        float[] a = new float[set.size()];
        int k = 0;
        for (Float f : set) a[k++] = f;
        return a;
    }

    private void buildMesh(int w, int h, float r) {
        meshW = w;
        meshH = h;
        float band = r > 0 ? Math.min(Math.max(r * 1.15f, Ui.dp(14)), Math.min(w, h) * 0.45f) : Ui.dp(16);
        float[] xs = lines(w, band), ys = lines(h, band);
        int nx = xs.length - 1, ny = ys.length - 1;
        int count = (nx + 1) * (ny + 1);
        verts = new float[count * 2];
        texR = new float[count * 2];
        texG = new float[count * 2];
        texB = new float[count * 2];
        float push = band * 0.55f;
        // The example's warp: noise at 0.008 per CSS pixel, displacement scale 70 (so +-35 px).
        float freq = 0.008f / Ui.density, scale = 35f * Ui.density * (style == DEEP ? 0.6f : 1f);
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
                float nxv = fractal(x * freq, y * freq) * scale;
                float nyv = fractal(x * freq + 41.7f, y * freq + 73.9f) * scale;
                verts[v] = x;
                verts[v + 1] = y;
                // Liquid warp everywhere, plus the rim magnifying what is just inside it;
                // red, green and blue bend by slightly different amounts at the edge.
                texR[v] = x + nxv - gx * push * g * 0.88f;
                texR[v + 1] = y + nyv - gy * push * g * 0.88f;
                texG[v] = x + nxv - gx * push * g;
                texG[v + 1] = y + nyv - gy * push * g;
                texB[v] = x + nxv - gx * push * g * 1.14f;
                texB[v + 1] = y + nyv - gy * push * g * 1.14f;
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
        // Specular: the example's "inset 1px 1px 0" highlight, a crisp line on the top and left
        // inner edges (the shape minus itself moved 1 CSS pixel right and down).
        android.graphics.Path a = new android.graphics.Path(), b = new android.graphics.Path();
        a.addRoundRect(new RectF(0, 0, w, h), r, r, android.graphics.Path.Direction.CW);
        float o = Ui.density;
        b.addRoundRect(new RectF(o, o, w + o, h + o), r, r, android.graphics.Path.Direction.CW);
        a.op(b, android.graphics.Path.Op.DIFFERENCE);
        highlight = a;
        // The light also catches the opposite (bottom and right) inner edge, more faintly.
        android.graphics.Path a2 = new android.graphics.Path(), b2 = new android.graphics.Path();
        a2.addRoundRect(new RectF(0, 0, w, h), r, r, android.graphics.Path.Direction.CW);
        b2.addRoundRect(new RectF(-o, -o, w - o, h - o), r, r, android.graphics.Path.Direction.CW);
        a2.op(b2, android.graphics.Path.Op.DIFFERENCE);
        backlight = a2;
        liquidSheen = new LinearGradient(0, 0, 0, h * 0.55f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    }

    private android.graphics.Path highlight, backlight;
    private LinearGradient liquidSheen;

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
        // Overlay: the example's 25 % white. Panels with text get a little shade under it
        // so white writing still reads; full-screen pages much more.
        if (style == DEEP) { flat.setColor(0x9E080A10); c.drawRect(rect, flat); }
        else if (style == DARK) { flat.setColor(0x24000000); c.drawRect(rect, flat); }
        flat.setColor(style == DEEP ? 0x14FFFFFF : style == DARK ? 0x14FFFFFF : 0x40FFFFFF);
        c.drawRect(rect, flat);
        // Glossy top: light falling on the upper half of the glass, as on a real lens.
        if (style != DEEP && liquidSheen != null) {
            flat.setColor(0xFFFFFFFF);
            flat.setShader(liquidSheen);
            c.drawRect(rect, flat);
            flat.setShader(null);
        }

        // Specular, as in the example: inset 0 0 5px white 75 % (a soft glow all round the inner
        // edge, drawn as fading rings), then inset 1px 1px 0 white 75 % (the crisp top-left line).
        float dp = Ui.density;
        float sigma = 2.5f * dp;
        float k = style == DEEP ? 0.5f : 1f;
        flat.setStyle(Paint.Style.STROKE);
        flat.setStrokeWidth(Math.max(1f, dp * 0.5f));
        RectF e = new RectF();
        float step = flat.getStrokeWidth();
        for (float in = step / 2f; in < sigma * 3f; in += step) {
            // Edge of a blurred shadow: half strength at the rim, falling away inside.
            double a = 0.75 * 0.5 * erfc(in / (sigma * Math.sqrt(2))) * k;
            if (a < 0.01) break;
            flat.setColor(Ui.withAlpha(0xFFFFFF, (int) Math.round(a * 255)));
            e.set(rect);
            e.inset(in, in);
            float rr = Math.max(0, r - in);
            c.drawRoundRect(e, rr, rr, flat);
        }
        flat.setStyle(Paint.Style.FILL);
        flat.setColor(Ui.withAlpha(0xFFFFFF, Math.round(0xBF * k)));
        if (highlight != null) c.drawPath(highlight, flat);
        if (backlight != null && style != DEEP) {
            flat.setColor(Ui.withAlpha(0xFFFFFF, Math.round(0x59 * k)));
            c.drawPath(backlight, flat);
        }
        c.restore();
    }

    /** Complementary error function (Abramowitz-Stegun), for the soft glow's fall-off. */
    private static double erfc(double x) {
        double t = 1.0 / (1.0 + 0.3275911 * x);
        double y = t * (0.254829592 + t * (-0.284496736 + t * (1.421413741 + t * (-1.453152027 + t * 1.061405429))));
        return y * Math.exp(-x * x);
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
