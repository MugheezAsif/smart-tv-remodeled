package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Full-screen overlays on Home: "Who's watching?" (shown when the TV wakes, if more than one
 * person uses it) and a small box for typing a name.
 */
final class WhoView extends FrameLayout {

    interface Listener {
        void pick(Prefs.Profile p);
    }

    private final LinearLayout box;
    private Listener listener;
    private Runnable onClose, closed;

    void setOnClosed(Runnable r) { closed = r; }

    WhoView(Context c) {
        super(c);
        setVisibility(GONE);
        setBackgroundColor(0xE60B0D12);
        box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        setClipChildren(false);
        setClipToPadding(false);
        addView(box, new LayoutParams(-2, -2, Gravity.CENTER));
    }

    boolean isShowing() { return getVisibility() == VISIBLE; }

    // ---------------------------------------------------------------- who's watching

    void showWho(Listener l, ProfilesPage cards) {
        box.setLayoutParams(new LayoutParams(-2, -2, Gravity.CENTER));
        listener = l;
        onClose = null;
        box.removeAllViews();
        Context c = getContext();
        TextView t = new TextView(c);
        t.setText("Who's watching?");
        Ui.text(t, 30, 300, Ui.INK);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(Ui.dp(16), Ui.dp(30), Ui.dp(16), Ui.dp(16));
        List<Prefs.Profile> all = Prefs.profiles(c);
        String cur = Prefs.currentId(c);
        View focus = null;
        for (final Prefs.Profile p : all) {
            View card = cards.card(p, false, v -> {
                if (listener != null) listener.pick(p);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(140), -2);
            if (row.getChildCount() > 0) lp.leftMargin = Ui.dp(16);
            row.addView(card, lp);
            if (p.id.equals(cur)) focus = card;
            final boolean firstCard = row.getChildCount() == 1;
            final int index = row.getChildCount() - 1, total = all.size();
            card.setOnKeyListener((v, code, e) -> e.getAction() == KeyEvent.ACTION_DOWN
                    && ((code == KeyEvent.KEYCODE_DPAD_LEFT && firstCard) || (code == KeyEvent.KEYCODE_DPAD_RIGHT && index == total - 1)
                    || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN));
        }
        box.addView(row);
        open();
        if (focus == null && row.getChildCount() > 0) focus = row.getChildAt(0);
        if (focus != null) focus.requestFocus();
        // Entrance: the faces rise in one after another.
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(Ui.dp(18));
            v.animate().alpha(1f).translationY(0).setStartDelay(120 + i * 60L).setDuration(480).setInterpolator(Page.EASE).start();
        }
    }

    // ---------------------------------------------------------------- typing a name

    interface NameDone { void onName(String name); }

    void askName(String heading, String start, final NameDone done) {
        listener = null;
        box.removeAllViews();
        final Context c = getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(28), Ui.dp(24), Ui.dp(28), Ui.dp(22));
        // A glass panel in the chosen style.
        FrameLayout panel = new FrameLayout(c);
        panel.addView(new GlassView(c, Ui.dp(24), GlassView.DEEP), new FrameLayout.LayoutParams(-1, -1));
        TextView t = new TextView(c);
        t.setText(heading);
        Ui.text(t, 18, 600, Ui.INK);
        card.addView(t);
        final EditText field = new EditText(c);
        field.setSingleLine(true);
        field.setText(start);
        field.setSelection(field.getText().length());
        field.setHint("Name");
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        Ui.text(field, 16, 500, Ui.INK);
        field.setHintTextColor(Ui.INK_FAINT);
        field.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        final GradientDrawable fb = new GradientDrawable();
        fb.setCornerRadius(Ui.dp(12));
        fb.setColor(0x1AFFFFFF);
        fb.setStroke(Ui.dp(2), 0x00FFFFFF);
        field.setBackground(fb);
        field.setOnFocusChangeListener((v, has) -> fb.setStroke(Ui.dp(2), has ? 0xFFFFFFFF : 0x00FFFFFF));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(Ui.dp(300), -2);
        flp.topMargin = Ui.dp(14);
        card.addView(field, flp);
        final TextView save = QuickPanel.pill(c, "Save");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.topMargin = Ui.dp(16);
        slp.gravity = Gravity.END;
        card.addView(save, slp);
        final Runnable finish = () -> {
            String name = field.getText().toString().trim();
            if (name.isEmpty()) { field.requestFocus(); return; }
            hideKeyboard(field);
            close();
            done.onName(name);
        };
        save.setOnClickListener(v -> finish.run());
        field.setOnEditorActionListener((v, action, e) -> {
            save.requestFocus();
            hideKeyboard(field);
            return true;
        });
        panel.addView(card, new FrameLayout.LayoutParams(-2, -2));
        box.addView(panel);
        // Sit above the on-screen keyboard, which covers the lower half.
        box.setLayoutParams(new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        ((LayoutParams) box.getLayoutParams()).topMargin = Ui.dp(50);
        onClose = () -> hideKeyboard(field);
        open();
        field.requestFocus();
        field.postDelayed(() -> {
            InputMethodManager im = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(field, 0);
        }, 250);
    }

    private static void hideKeyboard(View v) {
        InputMethodManager im = (InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- open and close

    private void open() {
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(260).setInterpolator(Page.EASE).start();
    }

    private int gen;

    void close() {
        if (onClose != null) onClose.run();
        onClose = null;
        if (closed != null) { Runnable r = closed; closed = null; r.run(); }
        final int g = ++gen;
        animate().alpha(0f).setDuration(200).withEndAction(() -> {
            if (g == gen) {
                setVisibility(GONE);
                box.removeAllViews();
            }
        }).start();
    }

    /** Back closes a name box, but not "Who's watching?" (someone has to be chosen). */
    boolean back() {
        if (!isShowing()) return false;
        if (listener == null) close();
        return true;
    }

    @Override
    public void setVisibility(int v) {
        if (v == VISIBLE) gen++;
        super.setVisibility(v);
    }
}
