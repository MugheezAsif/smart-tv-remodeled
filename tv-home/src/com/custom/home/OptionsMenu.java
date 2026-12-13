package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** A small frosted menu of actions that opens next to a tile (hold OK, or the Menu key). */
public class OptionsMenu extends FrameLayout {

    static final class Item {
        final String label;
        final Runnable action;
        Item(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    private final GlassView panel;
    private final LinearLayout list;
    private View anchor;
    private boolean showing;

    public OptionsMenu(Context c) {
        super(c);
        setVisibility(GONE);
        setClipChildren(false);
        setClipToPadding(false);
        panel = new GlassView(c, Ui.dp(16), GlassView.DEEP);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        panel.addView(list);
        addView(panel, new LayoutParams(-2, -2));
    }

    boolean isShowing() { return showing; }

    void show(View anchor, String title, List<Item> items) { show(anchor, title, items, 0); }

    /** focus: which item starts selected (the current value, for a list of choices). */
    void show(View anchor, String title, List<Item> items, final int focus) {
        this.anchor = anchor;
        list.removeAllViews();
        TextView head = new TextView(getContext());
        head.setText(title);
        Ui.text(head, 11, 600, Ui.INK_FAINT);
        head.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(6));
        list.addView(head);
        final List<View> rows = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            final TextView t = new TextView(getContext());
            t.setText(it.label);
            Ui.text(t, 13, 500, Ui.INK);
            t.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(24), Ui.dp(8));
            t.setFocusable(true);
            t.setClickable(true);
            t.setMinWidth(Ui.dp(150));
            final GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.dp(10));
            bg.setColor(0xFFFFFFFF);
            bg.setAlpha(0);
            t.setBackground(bg);
            t.setOnFocusChangeListener((v, has) -> {
                bg.setAlpha(has ? 255 : 0);
                t.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
            });
            final boolean first = i == 0, last = i == items.size() - 1;
            t.setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
                if (code == KeyEvent.KEYCODE_DPAD_UP && first) return true;
                if (code == KeyEvent.KEYCODE_DPAD_DOWN && last) return true;
                return false;
            });
            t.setOnClickListener(v -> {
                hide(false);
                it.action.run();
            });
            list.addView(t);
            rows.add(t);
        }
        setVisibility(VISIBLE);
        showing = true;
        panel.setAlpha(0f);
        panel.setScaleX(0.94f);
        panel.setScaleY(0.94f);
        // Place it once its size is known: above the tile, centred, kept on screen.
        panel.post(() -> {
            int[] a = new int[2], me = new int[2];
            anchor.getLocationInWindow(a);
            getLocationInWindow(me);
            int w = panel.getWidth(), h = panel.getHeight();
            float x, y;
            if ("beside".equals(anchor.getTag(R.id.home_tag))) {
                // A settings row: open just to its right, the current choice level with the row.
                x = a[0] - me[0] + anchor.getWidth() - Ui.dp(40);
                View fr = rows.get(Math.max(0, Math.min(focus, rows.size() - 1)));
                fr.measure(0, 0);
                float rowY = Ui.dp(6) + Ui.dp(26) + focus * fr.getMeasuredHeight();
                y = a[1] - me[1] + anchor.getHeight() / 2f - rowY - fr.getMeasuredHeight() / 2f;
                y = Math.max(Ui.dp(16), Math.min(y, getHeight() - h - Ui.dp(16)));
                panel.setPivotX(0);
                panel.setPivotY(h / 2f);
                if (x + w > getWidth() - Ui.dp(16)) {
                    // No room on the right (last column): open to the left of the row instead.
                    x = a[0] - me[0] - w - Ui.dp(12);
                    panel.setPivotX(w);
                }
            } else if (anchor instanceof Widget) {
                // Widgets sit on the right edge: open beside them, not over the cards below.
                x = a[0] - me[0] - w - Ui.dp(12);
                y = a[1] - me[1] + anchor.getHeight() / 2f - h / 2f;
                y = Math.max(Ui.dp(16), Math.min(y, getHeight() - h - Ui.dp(16)));
                panel.setPivotX(w);
                panel.setPivotY(h / 2f);
            } else {
                x = a[0] - me[0] + anchor.getWidth() / 2f - w / 2f;
                y = a[1] - me[1] - h - Ui.dp(4);
                if (y < Ui.dp(16)) y = a[1] - me[1] + anchor.getHeight() + Ui.dp(4);
                panel.setPivotX(w / 2f);
                panel.setPivotY(h);
            }
            x = Math.max(Ui.dp(16), Math.min(x, getWidth() - w - Ui.dp(16)));
            panel.setX(x);
            panel.setY(y);
            panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            rows.get(Math.max(0, Math.min(focus, rows.size() - 1))).requestFocus();
        });
    }

    /** Close; put focus back on the tile unless an action is taking it elsewhere. */
    void hide(boolean restoreFocus) {
        if (!showing) return;
        showing = false;
        panel.animate().alpha(0f).setDuration(120).withEndAction(() -> {
            setVisibility(GONE);
            list.removeAllViews();
        }).start();
        if (restoreFocus && anchor != null && anchor.isAttachedToWindow()) anchor.requestFocus();
    }

    static void blockFocus(ViewGroup g, boolean block) {
        g.setDescendantFocusability(block ? FOCUS_BLOCK_DESCENDANTS : FOCUS_AFTER_DESCENDANTS);
    }
}
