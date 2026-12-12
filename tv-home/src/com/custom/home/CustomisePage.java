package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Customise Home: every look-and-feel setting on one screen, in three columns. OK on a row
 * opens its choices beside it; the change shows on Home straight away.
 */
final class CustomisePage extends Page {

    interface Listener {
        void choose(View row, String title, List<OptionsMenu.Item> items, int focus);
        void customiseAction(String action);
    }

    static final String ACTION_TV_SETTINGS = "All TV settings";

    private final Listener listener;
    private final LinearLayout columns;
    private final List<Row> rows = new ArrayList<>();
    private View first;

    private final class Row extends Page.NoOverlap {
        final Prefs.Option option;
        final String action;
        final TextView name, value;
        final GradientDrawable bg = new GradientDrawable();

        Row(Context c, Prefs.Option option, String action) {
            super(c);
            this.option = option;
            this.action = action;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            setFocusable(true);
            setClickable(true);
            setTag(R.id.home_tag, "beside");
            bg.setCornerRadius(Ui.dp(10));
            bg.setColor(0x0FFFFFFF);
            setBackground(bg);
            name = new TextView(c);
            name.setText(option != null ? option.label : action);
            Ui.text(name, 12.5f, 500, Ui.INK);
            name.setSingleLine(true);
            value = new TextView(c);
            Ui.text(value, 11.5f, 500, Ui.INK_MUTE);
            value.setSingleLine(true);
            addView(name, new LayoutParams(0, -2, 1f));
            addView(value, new LayoutParams(-2, -2));
            if (option == null) value.setText("›");
            setOnFocusChangeListener((v, has) -> {
                bg.setColor(has ? 0xFFFFFFFF : 0x0FFFFFFF);
                name.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
                value.setTextColor(has ? 0xA60B0D12 : Ui.INK_MUTE);
            });
            setOnClickListener(v -> {
                if (option != null) openChoices(this);
                else listener.customiseAction(action);
            });
        }

        void paint() {
            if (option == null) return;
            String v = Prefs.label(getContext(), option);
            if (option == Prefs.EYE && TvService.instance == null) v += " · helper off";
            value.setText(v);
        }
    }

    CustomisePage(Context c, Page.Host host, Listener listener) {
        super(c, host, "Customise");
        this.listener = listener;
        count.setText("Changes show on Home straight away");
        columns = new NoOverlap(c);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -1);
        lp.topMargin = Ui.dp(14);
        content.addView(columns, lp);
        build();
    }

    @Override
    void build() {
        columns.removeAllViews();
        rows.clear();
        first = null;
        Context c = getContext();
        // Which sections go in which column: they are balanced so nothing needs to scroll.
        int[][] layout = {{0, 1}, {2, 3, 4}, {5, 6, 7}};
        for (int col = 0; col < layout.length; col++) {
            LinearLayout column = new NoOverlap(c);
            column.setOrientation(LinearLayout.VERTICAL);
            for (int si : layout[col]) {
                Prefs.Section s = Prefs.SECTIONS[si];
                TextView head = new TextView(c);
                head.setText(s.title);
                Ui.text(head, 11, 600, Ui.INK_FAINT);
                head.setPadding(Ui.dp(12), column.getChildCount() == 0 ? 0 : Ui.dp(14), 0, Ui.dp(6));
                column.addView(head);
                for (Prefs.Option o : s.options) addRow(column, new Row(c, o, null));
                for (String a : s.actions) addRow(column, new Row(c, null, a));
                if (col == 2 && si == 7) addRow(column, new Row(c, null, ACTION_TV_SETTINGS));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (col > 0) lp.leftMargin = Ui.dp(18);
            columns.addView(column, lp);
            final int colIndex = col;
            for (int i = 0; i < column.getChildCount(); i++) {
                View v = column.getChildAt(i);
                if (v instanceof Row) edgeKeys(v, colIndex == 0, colIndex == layout.length - 1, host);
            }
        }
        paint();
    }

    private void addRow(LinearLayout column, Row r) {
        r.setTag("card");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(32));
        lp.bottomMargin = Ui.dp(4);
        column.addView(r, lp);
        rows.add(r);
        if (first == null) first = r;
    }

    void paint() {
        for (Row r : rows) r.paint();
    }

    private void openChoices(final Row row) {
        final Prefs.Option o = row.option;
        Context c = getContext();
        String cur = Prefs.get(c, o);
        List<OptionsMenu.Item> items = new ArrayList<>();
        int focus = 0;
        for (int i = 0; i < o.values.length; i++) {
            final String v = o.values[i];
            boolean on = v.equals(cur);
            if (on) focus = i;
            items.add(new OptionsMenu.Item((on ? "✓  " : "     ") + o.labels[i], () -> {
                Prefs.set(getContext(), o, v);
                row.paint();
                row.requestFocus();
            }));
        }
        listener.choose(row, o.label, items, focus);
    }

    @Override
    void show() {
        paint();
        super.show();
    }

    @Override
    View firstFocus() { return first; }

    /** Keys used on rows: nothing special beyond the page edges. */
    static boolean isOk(int code) { return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER; }
}
