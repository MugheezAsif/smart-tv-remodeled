package com.custom.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * People: everyone who uses the TV, each with their own wallpaper, clock, apps and widgets.
 * A child's profile shows only the apps a parent picked, for as long a day as a parent allows.
 * The second view on this page picks a child's apps.
 */
final class ProfilesPage extends Page {

    interface Listener {
        void profileOptions(Prefs.Profile p, View from);
        void addProfile(boolean kids);
        void kidsAppsDone();
        List<Apps.App> allApps();
        void say(String m);
    }

    static final int[] LIMITS = {0, 30, 60, 90, 120, 180};

    private final Listener listener;
    private final LinearLayout body;
    private final List<View> cards = new ArrayList<>();
    private Prefs.Profile editing;   // non-null while choosing a child's apps

    ProfilesPage(Context c, Page.Host host, Listener listener) {
        super(c, host, "People");
        this.listener = listener;
        body = new NoOverlap(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.addView(body, new LinearLayout.LayoutParams(-1, -1));
    }

    /** A round avatar with the person's initial. */
    static View avatar(Context c, final Prefs.Profile p, final float sizeDp) {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), letter = new Paint(Paint.ANTI_ALIAS_FLAG);
        letter.setColor(0xFFFFFFFF);
        letter.setTextAlign(Paint.Align.CENTER);
        letter.setTypeface(Ui.inter(c, 600, true));
        View v = new View(c) {
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
                fill.setShader(new android.graphics.LinearGradient(0, 0, w, h, p.color, Ui.darken(p.color, 0.55f),
                        android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(w / 2f, h / 2f, r, fill);
                letter.setTextSize(r * 0.95f);
                cv.drawText(p.initial(), w / 2f, h / 2f - (letter.descent() + letter.ascent()) / 2f, letter);
            }
        };
        v.setContentDescription(p.name);
        return v;
    }

    /** Avatar, name and a line about the profile, as one focusable card. */
    View card(final Prefs.Profile p, boolean current, View.OnClickListener ok) {
        Context c = getContext();
        final LinearLayout col = new NoOverlap(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setFocusable(true);
        col.setClickable(true);
        col.setTag("card");
        col.setPadding(0, Ui.dp(14), 0, Ui.dp(12));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(20));
        bg.setColor(0x0FFFFFFF);
        bg.setStroke(Ui.dp(2), 0x00FFFFFF);
        col.setBackground(bg);
        View av = p != null ? avatar(c, p, 64) : plusAvatar(c);
        col.addView(av, new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
        TextView name = new TextView(c);
        Ui.text(name, 14, 600, Ui.INK);
        name.setPadding(0, Ui.dp(10), 0, 0);
        name.setGravity(Gravity.CENTER);
        TextView sub = new TextView(c);
        Ui.text(sub, 11, 500, Ui.INK_MUTE);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        sub.setGravity(Gravity.CENTER);
        if (p != null) {
            name.setText(p.name);
            String s = p.kids ? (p.limitMin > 0 ? limitLabel(p.limitMin) + " a day" : "No time limit")
                    + " · " + p.allowed.size() + (p.allowed.size() == 1 ? " app" : " apps") : "All apps";
            sub.setText(current ? "Watching now" : s);
            sub.setMaxLines(2);
        }
        col.addView(name);
        col.addView(sub);
        col.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0x26FFFFFF : 0x0FFFFFFF);
            bg.setStroke(Ui.dp(2), has ? 0xFFFFFFFF : 0x00FFFFFF);
            col.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(has ? 320 : 200)
                    .setInterpolator(has && !Ui.reduceMotion ? new OvershootInterpolator(1.3f) : decel()).start();
        });
        col.setOnClickListener(ok);
        return col;
    }

    static String limitLabel(int min) {
        if (min <= 0) return "No limit";
        if (min < 60) return min + " min";
        return min % 60 == 0 ? (min / 60) + (min == 60 ? " hour" : " hours") : (min / 60) + " h " + (min % 60) + " min";
    }

    private View plusAvatar(Context c) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        return new View(c) {
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1AFFFFFF);
                cv.drawCircle(w / 2f, h / 2f, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dp(2));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(0xCCFFFFFF);
                float s = r * 0.32f;
                cv.drawLine(w / 2f - s, h / 2f, w / 2f + s, h / 2f, p);
                cv.drawLine(w / 2f, h / 2f - s, w / 2f, h / 2f + s, p);
            }
        };
    }

    @Override
    void build() {
        body.removeAllViews();
        cards.clear();
        if (editing != null) { buildApps(); return; }
        title.setText("People");
        Context c = getContext();
        TextView hint = new TextView(c);
        Ui.text(hint, 12, 500, Ui.INK_MUTE);
        hint.setText("Each person gets their own wallpaper, clock, apps and widgets. Children see only the apps you pick.");
        hint.setPadding(Ui.dp(8), Ui.dp(4), 0, Ui.dp(14));
        body.addView(hint);
        LinearLayout row = new NoOverlap(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        String cur = Prefs.currentId(c);
        List<Prefs.Profile> all = Prefs.profiles(c);
        for (final Prefs.Profile p : all) {
            final View[] card = new View[1];
            card[0] = card(p, p.id.equals(cur), v -> listener.profileOptions(p, card[0]));
            addCard(row, card[0]);
        }
        if (all.size() < 6) {
            View add = card(null, false, v -> listener.addProfile(false));
            ((TextView) ((LinearLayout) add).getChildAt(1)).setText("Add person");
            ((TextView) ((LinearLayout) add).getChildAt(2)).setText("Their own Home");
            addCard(row, add);
            View kid = card(null, false, v -> listener.addProfile(true));
            ((TextView) ((LinearLayout) kid).getChildAt(1)).setText("Add child");
            ((TextView) ((LinearLayout) kid).getChildAt(2)).setText("Chosen apps, daily time");
            addCard(row, kid);
        }
        body.addView(row);
        count.setText(all.size() == 1 ? "1 person" : all.size() + " people");
        for (int i = 0; i < cards.size(); i++) edgeKeys(cards.get(i), i == 0, i == cards.size() - 1, host);
    }

    private void addCard(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(140), -2);
        if (row.getChildCount() > 0) lp.leftMargin = Ui.dp(14);
        row.addView(v, lp);
        cards.add(v);
    }

    // ---------------------------------------------------------------- a child's apps

    void chooseApps(Prefs.Profile p) {
        editing = p;
        build();
        ripple();
        View f = firstFocus();
        if (f != null) f.requestFocus();
    }

    private void buildApps() {
        Context c = getContext();
        title.setText(editing.name + "'s apps");
        count.setText(editing.allowed.size() + " chosen");
        TextView hint = new TextView(c);
        Ui.text(hint, 12, 500, Ui.INK_MUTE);
        hint.setText("OK ticks an app. Only ticked apps show for " + editing.name + ". Back when you're done.");
        hint.setPadding(Ui.dp(8), Ui.dp(4), 0, Ui.dp(10));
        body.addView(hint);
        List<Apps.App> apps = listener.allApps();
        final int cols = 6;
        LinearLayout row = null;
        int n = 0;
        for (final Apps.App a : apps) {
            if (a.isInput) continue;
            if (n % cols == 0) {
                row = new NoOverlap(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                body.addView(row);
            }
            final FrameLayout cellBox = new FrameLayout(c);
            cellBox.setClipChildren(false);
            cellBox.setClipToPadding(false);
            View cell = cell(a, 56, Ui.dp(112), null);
            cellBox.addView(cell);
            final TextView tick = new TextView(c);
            tick.setText("✓");
            Ui.text(tick, 12, 700, 0xFF0B0D12);
            tick.setGravity(Gravity.CENTER);
            GradientDrawable tb = new GradientDrawable();
            tb.setShape(GradientDrawable.OVAL);
            tb.setColor(0xFF6BE3A4);
            tick.setBackground(tb);
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.TOP | Gravity.END);
            tlp.rightMargin = Ui.dp(18);
            tlp.topMargin = Ui.dp(2);
            cellBox.addView(tick, tlp);
            tick.setVisibility(editing.allowed.contains(a.pkg) ? VISIBLE : INVISIBLE);
            final TileView t = tileOf(cell);
            t.setAlpha(editing.allowed.contains(a.pkg) ? 1f : 0.45f);
            t.setOnClickListener(v -> {
                boolean on = !editing.allowed.remove(a.pkg);
                if (on) editing.allowed.add(a.pkg);
                Prefs.update(getContext(), editing);
                tick.setVisibility(on ? VISIBLE : INVISIBLE);
                if (on) {
                    tick.setScaleX(0.3f);
                    tick.setScaleY(0.3f);
                    tick.animate().scaleX(1f).scaleY(1f).setInterpolator(new OvershootInterpolator(2.2f)).setDuration(320).start();
                }
                t.animate().alpha(on ? 1f : 0.45f).setDuration(200).start();
                count.setText(editing.allowed.size() + " chosen");
            });
            t.setOnLongClickListener(v -> true);
            final int index = n;
            // Arrows move exactly one tile in the grid (the menu is only reached with ◀ from the first column).
            t.setOnKeyListener((v, code, e) -> {
                if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
                int target;
                switch (code) {
                    case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                        if (index % cols == 0) { host.onPageExitLeft(); return true; }
                        target = index - 1;
                        break;
                    case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                        target = index % cols == cols - 1 ? -1 : index + 1;
                        break;
                    case android.view.KeyEvent.KEYCODE_DPAD_UP: target = index - cols; break;
                    case android.view.KeyEvent.KEYCODE_DPAD_DOWN: target = index + cols; break;
                    default: return false;
                }
                if (target >= 0 && target < cards.size()) cards.get(target).requestFocus();
                else if (code == android.view.KeyEvent.KEYCODE_DPAD_UP) return false;   // on to the top bar
                return true;
            });
            row.addView(cellBox, new LinearLayout.LayoutParams(Ui.dp(112), -2));
            cards.add(t);
            n++;
        }
    }

    /** Back while choosing apps returns to the people view; otherwise the page closes. */
    boolean back() {
        if (editing == null) return false;
        editing = null;
        build();
        listener.kidsAppsDone();
        if (!cards.isEmpty()) cards.get(0).requestFocus();
        return true;
    }

    @Override
    void onHidden() {
        editing = null;
    }

    @Override
    void show() {
        editing = null;
        build();
        super.show();
    }

    @Override
    View firstFocus() { return cards.isEmpty() ? null : cards.get(0); }
}
