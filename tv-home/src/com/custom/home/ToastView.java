package com.custom.home;

import android.content.Context;
import android.view.Gravity;
import android.widget.TextView;

/** A small frosted-glass message pill, in place of Android's grey toasts. */
public class ToastView extends GlassView {
    private final TextView text;
    private final Runnable hide = () -> animate().alpha(0f).translationY(-Ui.dp(8)).setDuration(260).start();

    public ToastView(Context c) {
        super(c, Ui.dp(22), GlassView.DARK);
        text = new TextView(c);
        Ui.text(text, 13, 500, Ui.INK);
        text.setPadding(Ui.dp(18), Ui.dp(9), Ui.dp(18), Ui.dp(9));
        addView(text, new LayoutParams(-2, -2, Gravity.CENTER));
        setAlpha(0f);
        setFocusable(false);
    }

    void show(CharSequence msg) {
        text.setText(msg);
        removeCallbacks(hide);
        setTranslationY(-Ui.dp(8));
        animate().alpha(1f).translationY(0).setDuration(240).start();
        postDelayed(hide, 2200);
    }
}
