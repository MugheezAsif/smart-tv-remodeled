package com.custom.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * A square app tile. When selected it lifts, grows, gets a white ring and a coloured shadow,
 * a streak of light passes across it once, and it tilts slightly in the direction you moved.
 * The tile's artwork is drawn once into a bitmap, so redraws are cheap.
 */
public class TileView extends View {

    static final int PLUS = 1;

    final Apps.App app;
    private final int kind;
    private final float pad;        // room around the tile for the ring
    private final float radius;
    private final Paint art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plus = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final RectF ringBox = new RectF();
    private final Path plusPath = new Path();
    private Surface plusBg;
    private final android.graphics.Matrix sheenMatrix = new android.graphics.Matrix();
    private Bitmap artBitmap;
    private float focus;            // 0..1
    private float sheenPos = -1f;   // -1 = not running
    private ValueAnimator focusAnim, sheenAnim;
    private final float lift;
    private final float scaleUp;

    public TileView(Context c, Apps.App app, int kind, float sizeDp) {
        super(c);
        this.app = app;
        this.kind = kind;
        pad = Ui.dp(8);
        radius = Ui.dp(sizeDp * 0.22f);
        lift = Ui.dp(4);
        scaleUp = 1.12f;
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(2f));
        ring.setColor(0xFFFFFFFF);
        plus.setStyle(Paint.Style.STROKE);
        plus.setStrokeWidth(Ui.dp(2f));
        plus.setStrokeCap(Paint.Cap.ROUND);
        plus.setColor(0xE6FFFFFF);
        setCameraDistance(9000 * Ui.density);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(Math.round(pad), Math.round(pad), Math.round(v.getWidth() - pad),
                        Math.round(v.getHeight() - pad), radius);
                o.setAlpha(0.9f);
            }
        });
        if (Build.VERSION.SDK_INT >= 28 && app != null) {
            setOutlineSpotShadowColor(app.color);
            setOutlineAmbientShadowColor(app.color);
        }
        if (kind == 0 && app != null) setContentDescription(app.label);
        else setContentDescription("Add apps");
    }

    float pad() { return pad; }

    // ---- optional name under the tile (customisation: "Names under tiles")
    private String name;
    private float labelH;
    private final android.text.TextPaint namePaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** Show the app's name in an extra strip below the tile; the view must be taller by labelHeight(). */
    void showName(boolean on) {
        name = on && app != null ? app.label : null;
        labelH = on ? labelHeight() : 0;
        namePaint.setTextSize(Ui.dp(10.5f * Ui.textScale));
        namePaint.setTypeface(Ui.inter(getContext(), 500, false));
        namePaint.setColor(0xD9FFFFFF);
        namePaint.setTextAlign(Paint.Align.CENTER);
        requestLayout();
    }

    static int labelHeight() { return Ui.dp(16 * Ui.textScale); }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float th = h - labelH;
        box.set(pad, pad, w - pad, th - pad);
        float g = Ui.dp(3);
        ringBox.set(pad - g, pad - g, w - pad + g, th - pad + g);
        setPivotX(w / 2f);
        setPivotY(th / 2f);
        renderArt();
        float sw = box.width();
        sheen.setShader(new LinearGradient(-sw * 0.35f, 0, 0, sw * 0.35f,
                new int[]{0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (focusAnim != null) focusAnim.cancel();
        if (sheenAnim != null) sheenAnim.cancel();
    }

    /** Use the app's ready-made artwork (made once, in the background, by Apps). */
    private void renderArt() {
        Bitmap b = app != null && kind != PLUS ? app.art : null;
        artBitmap = b;
        if (b == null || box.width() <= 0) { art.setShader(null); return; }
        BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(box.width() / b.getWidth(), box.height() / b.getHeight());
        m.postTranslate(box.left, box.top);
        sh.setLocalMatrix(m);
        art.setShader(sh);
    }

    /** Tile artwork at a fixed size, sharp even at the largest tile scaled up. */
    static final int ART_PX = 256;

    static Bitmap makeArt(Apps.App app) {
        int tw = ART_PX, th = ART_PX;
        Bitmap b = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (app.banner != null) {
            int sw = app.banner.getWidth(), shh = app.banner.getHeight();
            // Trim 6% off every side (rounded corners, borders), then fit the logo across the square.
            android.graphics.Rect src = new android.graphics.Rect(Math.round(sw * 0.06f), Math.round(shh * 0.06f),
                    Math.round(sw * 0.94f), Math.round(shh * 0.94f));
            float bw = tw, bh = bw * src.height() / src.width();
            RectF d = new RectF(0, (th - bh) / 2, tw, (th + bh) / 2);
            if (app.flatBanner) {
                // Extend the banner's own top and bottom rows: the fill matches it exactly, no seam.
                c.drawColor(app.edge);
                c.drawBitmap(app.banner, new android.graphics.Rect(src.left, src.top, src.right, src.top + 1),
                        new RectF(0, 0, tw, d.top + 1), p);
                c.drawBitmap(app.banner, new android.graphics.Rect(src.left, src.bottom - 1, src.right, src.bottom),
                        new RectF(0, d.bottom - 1, tw, th), p);
                c.drawBitmap(app.banner, src, d, p);
            } else {
                // Artwork: a soft, darkened, blurred copy fills the square behind the full banner.
                Bitmap soft = Blur.glass(app.banner, 48, 27, 3);
                float s = th / (float) soft.getHeight();
                float fw = soft.getWidth() * s;
                Paint dim = new Paint(Paint.FILTER_BITMAP_FLAG);
                c.drawBitmap(soft, null, new RectF((tw - fw) / 2, 0, (tw + fw) / 2, th), dim);
                c.drawColor(0x40000000);
                Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
                shade.setShadowLayer(Ui.dp(10), 0, Ui.dp(3), 0x80000000);
                c.drawRect(d, shade);
                c.drawBitmap(app.banner, src, d, p);
            }
        } else {
            p.setShader(new LinearGradient(0, 0, tw, th, Ui.darken(app.color, 0.55f), Ui.darken(app.color, 0.25f),
                    Shader.TileMode.CLAMP));
            c.drawRect(0, 0, tw, th, p);
            p.setShader(null);
            if (app.icon != null) {
                float s = tw * 0.5f;
                RectF d = new RectF((tw - s) / 2, (th - s) / 2, (tw + s) / 2, (th + s) / 2);
                c.drawBitmap(app.icon, null, d, p);
            }
        }
        return b;
    }

    /** Fading this view applies the opacity to each draw: no off-screen pass needed. */
    @Override
    public boolean hasOverlappingRendering() { return false; }

    @Override
    protected void onDraw(Canvas c) {
        if (kind == PLUS) {
            if (plusBg == null) plusBg = new Surface(radius, true);   // in the chosen glass style
            plusBg.setBounds(Math.round(box.left), Math.round(box.top), Math.round(box.right), Math.round(box.bottom));
            plusBg.draw(c);
            float cx = box.centerX(), cy = box.centerY(), s = box.width() * 0.16f;
            plusPath.reset();
            plusPath.moveTo(cx - s, cy);
            plusPath.lineTo(cx + s, cy);
            plusPath.moveTo(cx, cy - s);
            plusPath.lineTo(cx, cy + s);
            c.drawPath(plusPath, plus);
        } else if (artBitmap != null) {
            c.drawRoundRect(box, radius, radius, art);
        }
        if (sheenPos > -1f && sheenPos < 2f && sheen.getShader() != null) {
            sheenMatrix.setTranslate(box.left + sheenPos * box.width(), box.top);
            sheen.getShader().setLocalMatrix(sheenMatrix);
            c.drawRoundRect(box, radius, radius, sheen);
        }
        if (focus > 0f) {
            ring.setAlpha(Math.round(Math.min(1f, focus) * 255));
            c.drawRoundRect(ringBox, radius + Ui.dp(3), radius + Ui.dp(3), ring);
        }
        if (name != null) {
            CharSequence t = android.text.TextUtils.ellipsize(name, namePaint, box.width() + pad, android.text.TextUtils.TruncateAt.END);
            c.drawText(t, 0, t.length(), box.centerX(), box.bottom + pad * 0.6f + labelH * 0.7f, namePaint);
        }
    }

    @Override
    protected void onFocusChanged(boolean gained, int direction, android.graphics.Rect prev) {
        super.onFocusChanged(gained, direction, prev);
        animateFocus(gained);
        if (gained && Ui.sheen) runSheen();
    }

    private void animateFocus(boolean on) {
        if (focusAnim != null) focusAnim.cancel();
        focusAnim = ValueAnimator.ofFloat(focus, on ? 1f : 0f);
        // Selecting springs up with a slight overshoot; letting go settles smoothly.
        focusAnim.setDuration(on ? 340 : 220);
        focusAnim.setInterpolator(on && !Ui.reduceMotion ? new OvershootInterpolator(1.3f) : new DecelerateInterpolator(1.6f));
        focusAnim.addUpdateListener(a -> {
            focus = (Float) a.getAnimatedValue();
            float ring01 = Math.min(1f, Math.max(0f, focus));
            float s = 1f + (scaleUp - 1f) * focus;
            setScaleX(s);
            setScaleY(s);
            setTranslationY(-lift * focus);
            if (Ui.shadows) setTranslationZ(Ui.dp(16) * focus);
            invalidate();
        });
        focusAnim.start();
    }

    private void runSheen() {
        if (sheenAnim != null) sheenAnim.cancel();
        sheenAnim = ValueAnimator.ofFloat(-0.4f, 1.6f);
        sheenAnim.setStartDelay(120);
        sheenAnim.setDuration(750);
        sheenAnim.setInterpolator(new DecelerateInterpolator());
        sheenAnim.addUpdateListener(a -> {
            sheenPos = (Float) a.getAnimatedValue();
            invalidate();
        });
        sheenAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                sheenPos = -1f;
                invalidate();
            }
        });
        sheenAnim.start();
    }

    /** Opening an app: the tile swells and brightens, then calls back to launch. */
    void launchPulse(Runnable then) {
        animate().scaleX(scaleUp * 1.12f).scaleY(scaleUp * 1.12f).setDuration(150)
                .setInterpolator(new DecelerateInterpolator(2f)).withEndAction(() -> {
                    then.run();
                    postDelayed(() -> animate().scaleX(isFocused() ? scaleUp : 1f).scaleY(isFocused() ? scaleUp : 1f)
                            .setDuration(300).start(), 400);
                }).start();
    }

    /** Move mode: a gentle continuous bob so it is clear the tile can move. */
    private android.animation.ObjectAnimator bob;

    void setMoving(boolean on) {
        if (bob != null) { bob.cancel(); bob = null; }
        if (on) {
            bob = android.animation.ObjectAnimator.ofFloat(this, ROTATION, -2.5f, 2.5f);
            bob.setDuration(260);
            bob.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            bob.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            bob.start();
        } else {
            animate().rotation(0f).setDuration(150).start();
        }
    }

    /** Lean in the direction of travel, then settle. dir: -1 left, 1 right. */
    void tilt(int dir) {
        if (dir == 0 || Ui.reduceMotion) return;
        setRotationY(dir * 9f);
        animate().rotationY(0f).setDuration(420).setInterpolator(new OvershootInterpolator(1.4f)).start();
    }
}
