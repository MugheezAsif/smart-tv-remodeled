package com.custom.home;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A full-screen page over frosted glass (Apps, Inputs). It glides in from the menu side and its
 * tiles appear in a quick ripple. Tiles exist only while the page is open.
 */
abstract class Page extends FrameLayout {

    interface Host {
        void launch(Apps.App a, View from);
        void showOptions(Apps.App a, View from);
        void onPageClosed(Page p);
        void onPageExitLeft();
        /** The top bar's button for this page, where Up from the page's top row goes. */
        View barTarget();
    }

    /** Smooth "ease out" curve used by every transition. */
    static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    static final float TILE_DP = 72;

    final Host host;
    final LinearLayout content;
    final LinearLayout header;
    final TextView title, count;
    boolean open;
    String lastFocusedPkg;

    Page(Context c, Host host, String name) {
        super(c);
        this.host = host;
        setVisibility(GONE);
        glassBg = new GlassView(c, 0, GlassView.DEEP);
        addView(glassBg, new LayoutParams(-1, -1));
        content = new NoOverlap(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(Ui.CONTENT_X), Ui.dp(88), Ui.dp(48), 0);   // below the top bar
        header = new NoOverlap(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(c);
        title.setText(name);
        Ui.text(title, 24, 300, Ui.INK);
        title.setLetterSpacing(-0.02f);
        count = new TextView(c);
        Ui.text(count, 12, 400, Ui.INK_MUTE);
        count.setPadding(Ui.dp(10), Ui.dp(6), 0, 0);
        header.addView(title);
        header.addView(count);
        content.addView(header);
        addView(content, new LayoutParams(-1, -1));
    }

    abstract void build();

    /**
     * Arrow keys look for the next item inside the page first, so nothing outside the page can
     * steal focus; Up from the top row goes to the page's button in the top bar.
     */
    @Override
    public View focusSearch(View focused, int direction) {
        if (open && focused != null) {
            View v = android.view.FocusFinder.getInstance().findNextFocus(this, focused, direction);
            if (v != null) return v;
            if (direction == FOCUS_UP) {
                View bar = host.barTarget();
                if (bar != null) return bar;
            }
        }
        return super.focusSearch(focused, direction);
    }

    final GlassView glassBg;
    private boolean dirty;

    /** A row or cell whose parts don't overlap, so fading it needs no off-screen pass. */
    static class NoOverlap extends LinearLayout {
        NoOverlap(Context c) { super(c); }
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /**
     * Data changed. While open, rebuild now; while closed, rebuild when the TV is idle, so
     * opening the page never has to create tiles in the middle of its animation.
     */
    void requestBuild() {
        if (open) { build(); dirty = false; return; }
        if (dirty) return;
        dirty = true;
        android.os.Looper.myQueue().addIdleHandler(() -> {
            if (dirty && !open) { build(); dirty = false; }
            return false;
        });
    }

    /** Hook for resetting things like a search box after the page closes. */
    void onHidden() { }

    abstract View firstFocus();

    /**
     * Draw the page once, nearly transparent, while the TV is idle. The first real opening then
     * finds its text and shapes ready and stays smooth.
     */
    void prewarm() {
        if (open || getVisibility() == VISIBLE) return;
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setAlpha(0.01f);
        setVisibility(VISIBLE);
        postOnAnimation(() -> postOnAnimation(() -> {
            if (!open) {
                setVisibility(GONE);
                setAlpha(1f);
            }
            setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        }));
    }

    void show() {
        if (open) return;
        open = true;
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        if (dirty) { build(); dirty = false; }
        setVisibility(VISIBLE);
        setAlpha(1f);
        content.setAlpha(1f);
        glassBg.setAlpha(0f);
        glassBg.animate().alpha(1f).setStartDelay(0).setDuration(280).setInterpolator(EASE).start();
        header.setAlpha(0f);
        header.animate().alpha(1f).setDuration(320).setInterpolator(EASE).start();
        content.setTranslationX(-Ui.dp(24));
        content.animate().translationX(0).setDuration(440).setInterpolator(EASE).start();
        ripple();
        View f = firstFocus();
        if (f != null) f.requestFocus();
        else requestFocus();
    }

    void hide() {
        if (!open) return;
        open = false;
        View f = findFocus();
        if (f instanceof TileView && ((TileView) f).app != null) lastFocusedPkg = ((TileView) f).app.pkg;
        // Tiles fade first (directly, no off-screen copy), then the glass clears.
        content.animate().alpha(0f).translationX(-Ui.dp(12)).setDuration(150).setInterpolator(EASE).start();
        glassBg.animate().alpha(0f).setStartDelay(90).setDuration(230).setInterpolator(EASE).withEndAction(() -> {
            if (open) return;
            setVisibility(GONE);
            content.setAlpha(1f);
            onHidden();
        }).start();
        host.onPageClosed(this);
    }

    /** Tiles fade and rise in, each a moment after the one before (cheap: opacity and position). */
    void ripple() {
        if (Ui.reduceMotion) return;
        int[] n = {0};
        rippleIn(content, n);
    }

    private void rippleIn(ViewGroup g, int[] n) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if ("card".equals(v.getTag())) {
                long delay = Math.min(n[0]++, 24) * 22L;
                v.setAlpha(0f);
                v.setTranslationY(Ui.dp(14));
                v.animate().alpha(1f).translationY(0).setStartDelay(delay).setDuration(420).setInterpolator(EASE).start();
            } else if (v instanceof TileView) {
                View cell = (View) v.getParent();
                long delay = Math.min(n[0]++, 24) * 14L;
                cell.setAlpha(0f);
                cell.setTranslationY(Ui.dp(14));
                cell.animate().alpha(1f).translationY(0).setStartDelay(delay).setDuration(380).setInterpolator(EASE).start();
                return;
            } else if (v instanceof ViewGroup) {
                rippleIn((ViewGroup) v, n);
            }
        }
    }

    /** One tile with its name (and an optional second line) underneath. */
    View cell(final Apps.App a, float tileDp, int cellW, String subLine) {
        Context c = getContext();
        LinearLayout cell = new NoOverlap(c);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false);
        cell.setClipToPadding(false);
        final TileView t = new TileView(c, a, 0, tileDp);
        int size = Ui.dp(tileDp) + Math.round(t.pad() * 2);
        cell.addView(t, new LinearLayout.LayoutParams(size, size));
        final TextView label = new TextView(c);
        label.setText(a.label);
        Ui.text(label, 11, 500, Ui.INK_SOFT);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxWidth(cellW - Ui.dp(8));
        label.setPadding(0, Ui.dp(1), 0, subLine == null ? Ui.dp(12) : 0);
        cell.addView(label);
        if (subLine != null) {
            TextView sub = new TextView(c);
            sub.setText(subLine);
            Ui.text(sub, 10, 400, Ui.INK_FAINT);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setMaxWidth(cellW - Ui.dp(8));
            sub.setGravity(Gravity.CENTER_HORIZONTAL);
            sub.setPadding(0, Ui.dp(1), 0, Ui.dp(12));
            cell.addView(sub);
        }
        t.setOnClickListener(v -> host.launch(a, v));
        t.setOnLongClickListener(v -> {
            host.showOptions(a, v);
            return true;
        });
        t.setOnFocusChangeListener((v, has) -> {
            label.animate().alpha(has ? 1f : 0.8f).translationY(has ? Ui.dp(3) : 0).setDuration(200).setInterpolator(EASE).start();
            if (has) onTileFocused(t);
        });
        cell.setLayoutParams(new LinearLayout.LayoutParams(cellW, -2));
        return cell;
    }

    void onTileFocused(TileView t) { }

    /** Left on the first column goes to the menu. */
    static void edgeKeys(final View t, final boolean firstCol, final boolean lastCol, final Host host) {
        t.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && firstCol) { host.onPageExitLeft(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && lastCol) return true;
            return false;
        });
    }

    static TileView tileOf(View cell) {
        return (TileView) ((ViewGroup) cell).getChildAt(0);
    }

    static TextView sectionLabel(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        Ui.text(t, 12, 600, Ui.INK_MUTE);
        t.setLetterSpacing(0.02f);
        t.setPadding(Ui.dp(8), Ui.dp(10), 0, Ui.dp(2));
        return t;
    }

    static DecelerateInterpolator decel() { return new DecelerateInterpolator(1.6f); }
}
