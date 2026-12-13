package com.custom.home;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** HDMI ports, the antenna and AV, with what is connected to each. */
public class InputsPage extends Page {

    private final LinearLayout row;
    private List<Apps.App> inputs = new ArrayList<>();

    public InputsPage(Context c, Host host) {
        super(c, host, "Inputs");
        TextView hint = new TextView(c);
        hint.setText("OK to switch  ·  Hold OK to add an input to Home");
        Ui.text(hint, 11, 400, Ui.INK_FAINT);
        hint.setPadding(0, Ui.dp(6), 0, Ui.dp(20));
        content.addView(hint);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.addView(row);
    }

    void setInputs(List<Apps.App> list) {
        inputs = list;
        requestBuild();
    }

    @Override
    void build() {
        row.removeAllViews();
        count.setText(inputs.isEmpty() ? "None found" : "");
        int cellW = Ui.dp(124);
        for (int i = 0; i < inputs.size(); i++) {
            Apps.App a = inputs.get(i);
            View cell = cell(a, 96, cellW, a.status);
            edgeKeys(tileOf(cell), i == 0, i == inputs.size() - 1, host);
            row.addView(cell);
        }
    }

    @Override
    View firstFocus() {
        if (row.getChildCount() == 0) return null;
        if (lastFocusedPkg != null) {
            for (int i = 0; i < row.getChildCount(); i++) {
                TileView t = tileOf(row.getChildAt(i));
                if (lastFocusedPkg.equals(t.app.pkg)) return t;
            }
        }
        return tileOf(row.getChildAt(0));
    }
}
