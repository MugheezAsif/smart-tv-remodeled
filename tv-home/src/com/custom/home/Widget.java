package com.custom.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * One widget card on frosted glass. Each widget runs inside a guard: if filling it in fails,
 * it shows "Not available" and the rest of the home screen carries on.
 */
abstract class Widget extends FrameLayout {

    /** Card width and the scale of everything inside a card, matching the design mockup. */
    static final int WIDTH_DP = 221;
    static final float S = 0.8f;

    static int wd(float dp) { return Ui.dp(dp * S); }

    /** Card height on screen for a widget designed at heightDp(). */
    int cardHeight() { return Ui.dp((heightDp() - 22) * S + 23); }

    interface Host {
        void openPhonePage();
        void widgetOptions(Widget w);
        void say(String message);
        void launchPackage(String pkg);
    }

    final String kind;
    final Host host;
    final FrameLayout content;
    private final TextView broken;
    private final GradientDrawable ring = new GradientDrawable();
    private float focus;
    boolean shown;

    Widget(Context c, String kind, Host host) {
        super(c);
        this.kind = kind;
        this.host = host;
        setFocusable(true);
        setClickable(true);
        setClipChildren(false);
        addView(new GlassView(c, Ui.dp(15.4f), GlassView.DARK), new LayoutParams(-1, -1));
        content = new FrameLayout(c);
        content.setPadding(Ui.dp(13.4f), Ui.dp(11.5f), Ui.dp(13.4f), Ui.dp(11.5f));
        addView(content, new LayoutParams(-1, -1));
        broken = text(c, 12, 500, Ui.INK_MUTE);
        broken.setText(Widgets.title(kind) + " isn't available right now");
        broken.setGravity(Gravity.CENTER);
        broken.setVisibility(GONE);
        addView(broken, new LayoutParams(-1, -1));
        ring.setCornerRadius(Ui.dp(15.4f));
        ring.setStroke(Ui.dp(2), 0xFFFFFFFF);
        ring.setColor(0);
        ring.setAlpha(0);
        setForeground(ring);
        // Drawn once into a GPU texture and reused every frame until the card's content changes.
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setOnClickListener(v -> guard(this::onOk));
        setOnLongClickListener(v -> {
            host.widgetOptions(this);
            return true;
        });
        setOnFocusChangeListener((v, has) -> {
            // Liquid glass springs a little further, like a drop of water settling.
            float spring = Ui.glassMode == 3 ? 2.4f : 1.3f;
            animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f)
                    .setInterpolator(has && !Ui.reduceMotion ? new OvershootInterpolator(spring) : Page.decel())
                    .setDuration(has ? 340 : 220)
                    .setUpdateListener(a -> {
                        float f = (getScaleX() - 1f) / 0.045f;
                        ring.setAlpha(Math.round(Math.max(0f, Math.min(1f, f)) * 255));
                    }).start();
        });
    }

    float heightDp() { return 84; }

    /** Fill in the card from current data. */
    abstract void bind();

    /** OK pressed. */
    void onOk() { host.widgetOptions(this); }

    /**
     * A remote key while this widget has focus, before Home moves focus away. Return true to
     * keep it (a widget with its own buttons inside).
     */
    boolean onKey(int code) { return false; }

    /** The line under the widget's name while it is selected. */
    String hint() { return "OK for more \u00B7 hold OK for options"; }

    /** Extra items for this widget's options popup. */
    List<OptionsMenu.Item> options() { return new ArrayList<>(); }

    /** The home screen is visible: start any timers. */
    void onShow() { }

    /** The home screen is hidden: stop timers. */
    void onHide() { }

    /** Something in the shared settings changed ("weather", "note", "photos" and so on). */
    void onStoreChanged(String what) { }

    final void show() {
        shown = true;
        guard(this::onShow);
        refresh();
    }

    final void hide() {
        shown = false;
        guard(this::onHide);
    }

    final void refresh() { guard(this::bind); }

    final void guard(Runnable r) {
        try {
            r.run();
            if (broken.getVisibility() == VISIBLE) {
                broken.setVisibility(GONE);
                content.setVisibility(VISIBLE);
            }
        } catch (Throwable t) {
            android.util.Log.w("Widget", kind + " failed", t);
            content.setVisibility(INVISIBLE);
            broken.setVisibility(VISIBLE);
        }
    }

    @Override
    public boolean hasOverlappingRendering() { return false; }

    // ---------------------------------------------------------------- helpers

    static TextView text(Context c, float sp, int weight, int color) {
        TextView t = new TextView(c);
        Ui.text(t, sp * S, weight, color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        // Liquid glass is see-through: a soft dark halo keeps white text readable (as in the example).
        if (Ui.glassMode == 3) t.setShadowLayer(Ui.dp(3), 0, 0, 0x99000000);
        return t;
    }

    /** A view that paints itself with a lambda (icons, moon, clock face). */
    static final class Draw extends View {
        interface Painter { void paint(Canvas c, int w, int h, Paint p); }

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Painter painter;

        Draw(Context c, Painter painter) {
            super(c);
            this.painter = painter;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (painter != null) painter.paint(c, getWidth(), getHeight(), p);
        }
    }

    static LayoutParams at(int w, int h, int gravity) {
        return new LayoutParams(w, h, gravity);
    }
}
