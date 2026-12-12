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
    private static float mix = 1f;
    private static ValueAnimator mixAnim;

    /** New blurred wallpaper: every glass panel crossfades to it. */
    static void setSource(Bitmap b) {
        if (b == null || b == source) return;
        previous = source;
        source = b;
        if (mixAnim != null) mixAnim.cancel();
        mixAnim = ValueAnimator.ofFloat(0f, 1f);
        mixAnim.setDuration(1800);
        mixAnim.addUpdateListener(a -> {
            mix = (Float) a.getAnimatedValue();
            if (mix >= 1f) previous = null;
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
    private WeakReference<GlassView> self;

    public GlassView(Context c, float radius, int style) {
        super(c);
        this.radius = radius;
        this.style = style;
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
    }

    /** Fading this view applies the opacity to each draw: no off-screen pass needed. */
    @Override
    public boolean hasOverlappingRendering() { return false; }

    @Override
    protected void onDraw(Canvas c) {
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
}
