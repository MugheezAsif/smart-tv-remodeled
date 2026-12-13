package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Choose which widgets are on the home screen (up to three, in the order you pick them). */
final class WidgetsPage extends Page {

    static final int COLS = 3;

    interface Listener {
        void onWidgetsChanged();
        void say(String m);
    }

    private final Listener listener;
    private final LinearLayout grid;
    private final List<Card> cards = new ArrayList<>();
    private String focusKind;

    private final class Card extends FrameLayout {
        final String kind;
        final TextView badge;
        final GradientDrawable badgeBg = new GradientDrawable();
        final GradientDrawable ring = new GradientDrawable();

        Card(Context c, String kind) {
            super(c);
            this.kind = kind;
            setTag("card");
            setFocusable(true);
            setClickable(true);
            // A plain translucent card: the page behind is already frosted glass.
            GradientDrawable fill = new GradientDrawable();
            fill.setCornerRadius(Ui.dp(18));
            fill.setColor(0x14FFFFFF);
            fill.setStroke(Math.max(1, Ui.dp(0.5f)), 0x1FFFFFFF);
            setBackground(fill);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Ui.dp(14), Ui.dp(11), Ui.dp(14), Ui.dp(10));
            TextView t = Widget.text(c, 14, 600, Ui.INK);
            t.setText(Widgets.title(kind));
            TextView d = Widget.text(c, 11, 500, Ui.INK_MUTE);
            d.setSingleLine(false);
            d.setMaxLines(2);
            d.setText(Widgets.description(kind));
            d.setPadding(0, Ui.dp(3), Ui.dp(40), 0);
            col.addView(t);
            col.addView(d);
            addView(col, new LayoutParams(-1, -1));
            badge = Widget.text(c, 10, 700, 0xFF0B0D12);
            badge.setGravity(Gravity.CENTER);
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(0xFFFFFFFF);
            badge.setBackground(badgeBg);
            LayoutParams blp = new LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.TOP | Gravity.END);
            blp.topMargin = Ui.dp(10);
            blp.rightMargin = Ui.dp(10);
            addView(badge, blp);
            ring.setCornerRadius(Ui.dp(18));
            ring.setStroke(Ui.dp(2), 0xFFFFFFFF);
            ring.setAlpha(0);
            setForeground(ring);
            setOnClickListener(v -> toggle(this));
            setOnFocusChangeListener((v, has) -> {
                if (has) focusKind = kind;
                ring.setAlpha(has ? 255 : 0);
                animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                        .setInterpolator(has ? new OvershootInterpolator(1.3f) : decel()).setDuration(has ? 320 : 200).start();
            });
        }

        void paint(List<String> on) {
            int i = on.indexOf(kind);
            if (i < 0) {
                badge.setVisibility(INVISIBLE);
            } else {
                badge.setVisibility(VISIBLE);
                badge.setText(String.valueOf(i + 1));
            }
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    WidgetsPage(Context c, Page.Host host, Listener listener) {
        super(c, host, "Widgets");
        this.listener = listener;
        TextView hint = Widget.text(c, 12, 500, Ui.INK_MUTE);
        hint.setText("OK adds or removes a widget. Up to 3 on Home, shown in the order of their numbers.");
        hint.setPadding(Ui.dp(8), Ui.dp(4), 0, Ui.dp(8));
        content.addView(hint);
        grid = new NoOverlap(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        content.addView(grid);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        build();
    }

    @Override
    void build() {
        grid.removeAllViews();
        cards.clear();
        Context c = getContext();
        LinearLayout row = null;
        for (int i = 0; i < Widgets.KINDS.length; i++) {
            if (i % COLS == 0) {
                row = new NoOverlap(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.topMargin = Ui.dp(i == 0 ? 4 : 10);
                grid.addView(row, lp);
            }
            Card card = new Card(c, Widgets.KINDS[i]);
            edgeKeys(card, i % COLS == 0, i % COLS == COLS - 1 || i == Widgets.KINDS.length - 1, host);
            cards.add(card);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(Widget.WIDTH_DP), Ui.dp(70));
            if (i % COLS > 0) lp.leftMargin = Ui.dp(12);
            row.addView(card, lp);
        }
        paint();
    }

    private void paint() {
        List<String> on = Widgets.chosen(getContext());
        for (Card c : cards) c.paint(on);
        count.setText(on.size() + " of " + Widgets.MAX + " on Home");
    }

    private void toggle(Card card) {
        List<String> on = new ArrayList<>(Widgets.chosen(getContext()));
        if (on.contains(card.kind)) {
            on.remove(card.kind);
        } else if (on.size() >= Widgets.MAX) {
            listener.say("Home has room for 3 widgets. Remove one first.");
            return;
        } else {
            on.add(card.kind);
            card.badge.setScaleX(0.4f);
            card.badge.setScaleY(0.4f);
            card.badge.animate().scaleX(1f).scaleY(1f).setInterpolator(new OvershootInterpolator(2.2f)).setDuration(360).start();
        }
        Widgets.setChosen(getContext(), on);
        paint();
        listener.onWidgetsChanged();
    }

    /** Open with this widget selected (from a widget's options). */
    void focusOn(String kind) { focusKind = kind; }

    @Override
    void show() {
        paint();
        super.show();
    }

    @Override
    View firstFocus() {
        for (Card c : cards) if (c.kind.equals(focusKind)) return c;
        return cards.isEmpty() ? null : cards.get(0);
    }
}
