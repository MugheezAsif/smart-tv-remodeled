package com.custom.home;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Ambient glow: the selected app's colour spills softly up from the bottom of the screen. */
public class GlowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator argb = new ArgbEvaluator();
    private float cx = -1f;
    private int color = 0;
    private ValueAnimator anim;
    boolean enabled = true;

    public GlowView(Context c) {
        super(c);
    }

    void moveTo(float x, int target) {
        if (!enabled) return;
        if (anim != null) anim.cancel();
        if (cx < 0) {
            cx = x;
            color = Ui.withAlpha(target, 0);
        }
        final float fromX = cx;
        final int fromC = color;
        final int toC = Ui.withAlpha(target, 0xA0);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(480);
        anim.setInterpolator(new DecelerateInterpolator(1.5f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            cx = fromX + (x - fromX) * f;
            color = (Integer) argb.evaluate(f, fromC, toC);
            invalidate();
        });
        anim.start();
    }

    void clear() {
        if (anim != null) anim.cancel();
        color = 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if ((color >>> 24) == 0 || cx < 0) return;
        float h = getHeight(), r = getWidth() * 0.3f;
        paint.setShader(new RadialGradient(cx, h, r, new int[]{color, Ui.withAlpha(color, (color >>> 24) / 3), 0},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.62f, cx, h);
        c.drawCircle(cx, h, r, paint);
        c.restore();
    }
}
