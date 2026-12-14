package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Four-digit PIN entry for parents. Type with the remote's number keys, or use ▲ ▼ to pick a
 * digit and ▶ or OK to move on. Back deletes; Back with nothing typed cancels.
 */
final class PinPad extends FrameLayout {

    interface Done {
        /** Return false to shake and clear (wrong PIN). */
        boolean onPin(String pin);
    }

    private final TextView[] boxes = new TextView[4];
    private final GradientDrawable[] boxBg = new GradientDrawable[4];
    private final TextView title, hint;
    private final LinearLayout card, row;
    private final FrameLayout panel;   // the glass behind the card
    private final StringBuilder typed = new StringBuilder();
    private int picking = -1;   // digit being chosen with the arrows, -1 = none
    private Done done;
    private Runnable cancel;

    PinPad(Context c) {
        super(c);
        setBackgroundColor(0xB3000000);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setVisibility(GONE);
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(32), Ui.dp(26), Ui.dp(32), Ui.dp(24));
        // A glass panel in the chosen style, like the quick panel and menus.
        panel = new FrameLayout(c);
        panel.addView(new GlassView(c, Ui.dp(24), GlassView.DEEP), new LayoutParams(-1, -1));
        panel.addView(card, new LayoutParams(-2, -2));
        title = new TextView(c);
        Ui.text(title, 18, 600, Ui.INK);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(18), 0, Ui.dp(16));
        for (int i = 0; i < 4; i++) {
            TextView b = new TextView(c);
            Ui.text(b, 22, 600, Ui.INK);
            b.setGravity(Gravity.CENTER);
            boxBg[i] = new GradientDrawable();
            boxBg[i].setCornerRadius(Ui.dp(12));
            b.setBackground(boxBg[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(54));
            if (i > 0) lp.leftMargin = Ui.dp(10);
            row.addView(b, lp);
            boxes[i] = b;
        }
        card.addView(row);
        hint = new TextView(c);
        Ui.text(hint, 11, 500, Ui.INK_MUTE);
        hint.setGravity(Gravity.CENTER);
        hint.setText("Number keys, or ▲ ▼ to pick a digit and ▶ for the next");
        card.addView(hint);
        addView(panel, new LayoutParams(-2, -2, Gravity.CENTER));
    }

    private View before;

    void ask(String heading, Done done, Runnable cancel) {
        View f = getRootView().findFocus();
        if (f != null && f != this) before = f;
        this.done = done;
        this.cancel = cancel;
        gen++;
        title.setText(heading);
        typed.setLength(0);
        picking = -1;
        paint();
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(180).start();
        panel.setScaleX(0.95f);
        panel.setScaleY(0.95f);
        panel.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Page.EASE).start();
        requestFocus();
    }

    boolean isShowing() { return getVisibility() == VISIBLE; }

    private int gen;

    void close() {
        final int g = ++gen;
        animate().alpha(0f).setDuration(150).withEndAction(() -> { if (g == gen) setVisibility(GONE); }).start();
        // Give focus back to where it was, unless the PIN's action already moved it somewhere.
        if (hasFocus() || isFocused()) {
            if (before != null && before.isAttachedToWindow() && before.isShown()) before.requestFocus();
            else clearFocus();
        }
        before = null;
    }

    private void paint() {
        for (int i = 0; i < 4; i++) {
            boolean cur = i == typed.length();
            String s = i < typed.length() ? "•" : (cur && picking >= 0 ? String.valueOf(picking) : "");
            boxes[i].setText(s);
            boxBg[i].setColor(cur ? 0x33FFFFFF : 0x14FFFFFF);
            boxBg[i].setStroke(Ui.dp(cur ? 2 : 1), cur ? 0xFFFFFFFF : 0x26FFFFFF);
        }
    }

    private void add(int digit) {
        if (typed.length() >= 4) return;
        typed.append(digit);
        picking = -1;
        paint();
        if (typed.length() == 4) {
            final String pin = typed.toString();
            postDelayed(() -> {
                if (done != null && done.onPin(pin)) {
                    close();
                } else {
                    typed.setLength(0);
                    paint();
                    row.animate().translationX(Ui.dp(10)).setDuration(60).withEndAction(() ->
                            row.animate().translationX(-Ui.dp(10)).setDuration(80).withEndAction(() ->
                                    row.animate().translationX(0).setDuration(60).start()).start()).start();
                }
            }, 120);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (getVisibility() != VISIBLE) return super.dispatchKeyEvent(e);
        int c = e.getKeyCode();
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_9) { add(c - KeyEvent.KEYCODE_0); return true; }
        switch (c) {
            case KeyEvent.KEYCODE_DPAD_UP:
                picking = picking < 0 ? 0 : (picking + 1) % 10;
                paint();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                picking = picking < 0 ? 9 : (picking + 9) % 10;
                paint();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (picking >= 0) add(picking);
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DEL:
                if (typed.length() > 0) {
                    typed.setLength(typed.length() - 1);
                    picking = -1;
                    paint();
                } else if (c == KeyEvent.KEYCODE_BACK) {
                    close();
                    if (cancel != null) cancel.run();
                }
                return true;
        }
        return true;   // nothing behind the pad reacts while it is open
    }

    /** Ask for the parent PIN (or set one the first time), then run the action. */
    static void guard(PinPad pad, Context c, String why, Runnable then) {
        final String pin = Prefs.pin(c);
        if (pin == null) {
            pad.ask("Choose a parent PIN", first -> {
                pad.post(() -> pad.ask("Type it again to confirm", second -> {
                    if (!second.equals(first)) return false;
                    Prefs.setPin(c, second);
                    then.run();
                    return true;
                }, null));
                return true;
            }, null);
        } else {
            pad.ask(why, p -> {
                if (!p.equals(pin)) return false;
                then.run();
                return true;
            }, null);
        }
    }

    @Override public boolean hasOverlappingRendering() { return false; }
}
