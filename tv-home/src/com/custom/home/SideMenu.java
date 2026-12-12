package com.custom.home;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The menu on the left. A slim column of icons on frosted glass; when you move onto it, it
 * widens to show labels. Only opacity animates, so opening it is cheap at 120 Hz.
 */
public class SideMenu extends FrameLayout {

    static final int SEARCH = 0, HOME = 1, APPS = 2, INPUTS = 3, ART = 4, WIDGETS = 5, PHONE = 6, SETTINGS = 7;
    private static final String[] LABELS = {"Search", "Home", "Apps", "Inputs", "Art", "Widgets", "Phone", "Settings"};
    private static final int[] ICONS = {R.drawable.ic_search, R.drawable.ic_home, R.drawable.ic_apps,
            R.drawable.ic_input, R.drawable.ic_art, R.drawable.ic_widgets, R.drawable.ic_phone, R.drawable.ic_settings};

    interface Host {
        void onMenuSelect(int item);
        /** Right arrow out of the menu: put focus back on the current page. */
        void onMenuExit();
    }

    static final int COLLAPSED_DP = 48, EXPANDED_DP = 172, ROW_DP = 36;

    private final Host host;
    private final View dim;
    private final GlassView narrow, wide;
    private final List<Row> rows = new ArrayList<>();
    private int current = HOME;
    private boolean open;

    private final class Row extends LinearLayout {
        final ImageView icon;
        final TextView label;
        final GradientDrawable bg = new GradientDrawable();
        final View dot;

        Row(Context c, int i) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(ROW_DP / 2f));
            bg.setColor(0xFFFFFFFF);
            bg.setAlpha(0);
            setBackground(bg);
            FrameLayout iconBox = new FrameLayout(c);
            icon = new ImageView(c);
            icon.setImageResource(ICONS[i]);
            iconBox.addView(icon, new FrameLayout.LayoutParams(Ui.dp(16), Ui.dp(16), Gravity.CENTER));
            dot = new View(c);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(0xFFFFFFFF);
            dot.setBackground(d);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Ui.dp(4), Ui.dp(4), Gravity.CENTER_VERTICAL | Gravity.START);
            dlp.leftMargin = Ui.dp(1);
            iconBox.addView(dot, dlp);
            addView(iconBox, new LayoutParams(Ui.dp(COLLAPSED_DP - 12), Ui.dp(ROW_DP)));
            label = new TextView(c);
            label.setText(LABELS[i]);
            Ui.text(label, 12, 500, Ui.INK);
            label.setAlpha(0f);
            addView(label);
            setContentDescription(LABELS[i]);
            final int item = i;
            setOnClickListener(v -> host.onMenuSelect(item));
            setOnFocusChangeListener((v, has) -> {
                paint();
                if (has) expand(true);
                else postDelayed(() -> { if (!hasFocusInside()) expand(false); },
                        Math.max(0, holdUntil - android.os.SystemClock.uptimeMillis()));
            });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { host.onMenuExit(); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) return true;
                if (code == KeyEvent.KEYCODE_DPAD_UP && item == 0) return true;
                if (code == KeyEvent.KEYCODE_DPAD_DOWN && item == LABELS.length - 1) return true;
                return false;
            });
        }

        void paint() {
            boolean f = isFocused();
            boolean cur = rows.indexOf(this) == current;
            bg.setAlpha(f ? 255 : 0);
            int ink = f ? 0xFF0B0D12 : cur ? Ui.INK : 0x99FFFFFF;
            icon.setColorFilter(ink);
            label.setTextColor(ink);
            label.setTypeface(Ui.inter(getContext(), f || cur ? 600 : 500, false));
            dot.setVisibility(cur && !f ? VISIBLE : INVISIBLE);
        }
    }

    public SideMenu(Context c, Host host) {
        super(c);
        this.host = host;
        setClipChildren(false);

        // Darkens the screen behind the open menu.
        dim = new View(c);
        dim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xB3000000, 0x66000000, 0}));
        dim.setAlpha(0f);
        addView(dim, new LayoutParams(Ui.dp(420), -1));

        FrameLayout panel = new FrameLayout(c);
        narrow = new GlassView(c, Ui.dp(26), GlassView.DARK);
        wide = new GlassView(c, Ui.dp(26), GlassView.DEEP);
        wide.setAlpha(0f);
        panel.addView(narrow, new LayoutParams(Ui.dp(COLLAPSED_DP), -1));
        panel.addView(wide, new LayoutParams(Ui.dp(EXPANDED_DP), -1));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        for (int i = 0; i < LABELS.length; i++) {
            Row r = new Row(c, i);
            rows.add(r);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(EXPANDED_DP - 12), Ui.dp(ROW_DP));
            if (i > 0) lp.topMargin = Ui.dp(4);
            col.addView(r, lp);
        }
        panel.addView(col, new LayoutParams(-2, -2));
        LayoutParams plp = new LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START);
        plp.leftMargin = Ui.dp(20);
        addView(panel, plp);
        for (Row r : rows) r.paint();
    }

    private long holdUntil;

    /** A page is about to cover the screen: drop the dimming at once (the page's glass replaces it). */
    void pageOpening() {
        dim.animate().cancel();
        dim.setAlpha(0f);
    }

    boolean isOpen() { return open; }

    void setCurrent(int item) {
        current = item;
        for (Row r : rows) r.paint();
    }

    int current() { return current; }

    /** Move focus into the menu, on the current page's item. */
    void enter() {
        rows.get(current).requestFocus();
    }

    private boolean hasFocusInside() {
        for (Row r : rows) if (r.isFocused()) return true;
        return false;
    }

    private void expand(boolean on) {
        if (open == on) return;
        open = on;
        DecelerateInterpolator di = new DecelerateInterpolator(1.6f);
        int ms = on ? 220 : 180;
        wide.animate().alpha(on ? 1f : 0f).setDuration(ms).setInterpolator(di).start();
        narrow.animate().alpha(on ? 0f : 1f).setDuration(ms).start();
        if (on) dim.animate().alpha(1f).setDuration(ms).start();
        else if (dim.getAlpha() > 0f) dim.animate().alpha(0f).setDuration(ms).start();
        for (Row r : rows) {
            r.label.animate().alpha(on ? 1f : 0f).translationX(on ? 0 : -Ui.dp(6)).setDuration(ms).setInterpolator(di).start();
        }
    }

    static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }
}
