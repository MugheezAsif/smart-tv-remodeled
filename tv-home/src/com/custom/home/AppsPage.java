package com.custom.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** All apps: search at the top, then the apps used recently, then everything A–Z. */
public class AppsPage extends Page {

    static final int COLS = 8;

    private final ScrollView scroll;
    private final LinearLayout body;
    private final EditText search;
    private final LinearLayout searchBox;
    private List<Apps.App> apps = new ArrayList<>();
    private List<Apps.App> recents = new ArrayList<>();
    private String query = "";
    private final int cellW;

    public AppsPage(Context c, Host host) {
        super(c, host, "Apps");
        cellW = (Ui.dp(960) - Ui.dp(Ui.CONTENT_X) - Ui.dp(40)) / COLS;

        // Search pill on the right of the title.
        View spacer = new View(c);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        searchBox = new LinearLayout(c);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        final GradientDrawable sbg = new GradientDrawable();
        sbg.setCornerRadius(Ui.dp(17));
        sbg.setColor(0x1FFFFFFF);
        sbg.setStroke(Math.max(1, Ui.dp(1)), 0x26FFFFFF);
        searchBox.setBackground(sbg);
        final ImageView glass = new ImageView(c);
        glass.setImageResource(R.drawable.ic_search);
        glass.setColorFilter(Ui.INK_MUTE);
        searchBox.addView(glass, new LinearLayout.LayoutParams(Ui.dp(15), Ui.dp(15)));
        search = new EditText(c);
        search.setHint("Search apps");
        search.setHintTextColor(Ui.INK_FAINT);
        Ui.text(search, 13, 500, Ui.INK);
        search.setBackground(null);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE);
        search.setPadding(Ui.dp(8), 0, 0, 0);
        searchBox.addView(search, new LinearLayout.LayoutParams(Ui.dp(200), Ui.dp(34)));
        header.addView(searchBox, new LinearLayout.LayoutParams(-2, Ui.dp(34)));
        search.setOnFocusChangeListener((v, has) -> {
            sbg.setColor(has ? 0xF2FFFFFF : 0x1FFFFFFF);
            search.setTextColor(has ? 0xFF0B0D12 : Ui.INK);
            search.setHintTextColor(has ? 0x990B0D12 : Ui.INK_FAINT);
            glass.setColorFilter(has ? 0xFF0B0D12 : Ui.INK_MUTE);
            searchBox.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f).setDuration(220).setInterpolator(EASE).start();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) {
                query = e.toString().trim().toLowerCase(Locale.ROOT);
                requestBuild();
            }
        });
        search.setOnEditorActionListener((v, id, e) -> {
            hideKeyboard();
            View f = firstTile();
            if (f != null) f.requestFocus();
            return true;
        });
        search.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                hideKeyboard();
                View f = firstTile();
                if (f != null) { f.requestFocus(); return true; }
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && search.getSelectionStart() == 0) { host.onPageExitLeft(); return true; }
            return false;
        });

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setSmoothScrollingEnabled(true);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(0, Ui.dp(8), 0, Ui.dp(36));
        scroll.addView(body);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    void setApps(List<Apps.App> list) {
        apps = list;
        requestBuild();
    }

    void setRecents(List<Apps.App> r) {
        if (samePkgs(r, recents)) return;
        recents = r;
        requestBuild();
    }

    private static boolean samePkgs(List<Apps.App> a, List<Apps.App> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).pkg.equals(b.get(i).pkg)) return false;
        return true;
    }

    /** Open with the search field ready for typing. */
    void showSearch() {
        show();
        search.requestFocus();
        search.post(() -> {
            InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(search, 0);
        });
    }

    /** Back: first clear a search, then close. */
    boolean back() {
        if (!query.isEmpty()) {
            search.setText("");
            View f = firstTile();
            if (f != null) f.requestFocus();
            return true;
        }
        return false;
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    @Override
    void build() {
        View f = findFocus();
        String keep = f instanceof TileView && ((TileView) f).app != null ? ((TileView) f).app.pkg : null;
        boolean searching = !query.isEmpty();
        body.removeAllViews();
        List<Apps.App> shown = new ArrayList<>();
        for (Apps.App a : apps) {
            if (!searching || a.label.toLowerCase(Locale.ROOT).contains(query)) shown.add(a);
        }
        count.setText(searching ? shown.size() + " found" : apps.size() + " apps");
        if (!searching && !recents.isEmpty()) {
            body.addView(sectionLabel(getContext(), "Recent"));
            addRows(recents.subList(0, Math.min(COLS, recents.size())));
            body.addView(sectionLabel(getContext(), "All apps"));
        }
        if (shown.isEmpty()) {
            TextView none = new TextView(getContext());
            none.setText("No apps match “" + query + "”");
            Ui.text(none, 14, 400, Ui.INK_MUTE);
            none.setPadding(Ui.dp(8), Ui.dp(24), 0, 0);
            body.addView(none);
        } else {
            addRows(shown);
        }
        if (keep != null && !search.hasFocus()) {
            View t = findTile(keep);
            if (t != null) t.requestFocus();
        }
    }

    private void addRows(List<Apps.App> list) {
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % COLS == 0) {
                row = new NoOverlap(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                body.addView(row);
            }
            View cell = cell(list.get(i), TILE_DP, cellW, null);
            edgeKeys(tileOf(cell), i % COLS == 0, i % COLS == COLS - 1 || i == list.size() - 1, host);
            row.addView(cell);
        }
    }

    @Override
    void onHidden() {
        if (!query.isEmpty()) search.setText("");
        scroll.scrollTo(0, 0);
    }

    private View firstTile() {
        for (int r = 0; r < body.getChildCount(); r++) {
            View row = body.getChildAt(r);
            if (row instanceof LinearLayout && ((LinearLayout) row).getChildCount() > 0) {
                return tileOf(((LinearLayout) row).getChildAt(0));
            }
        }
        return null;
    }

    private View findTile(String pkg) {
        // Prefer the A–Z grid over the Recent row.
        View found = null;
        for (int r = 0; r < body.getChildCount(); r++) {
            View row = body.getChildAt(r);
            if (!(row instanceof LinearLayout)) continue;
            LinearLayout lr = (LinearLayout) row;
            for (int i = 0; i < lr.getChildCount(); i++) {
                TileView t = tileOf(lr.getChildAt(i));
                if (t.app != null && pkg.equals(t.app.pkg)) found = t;
            }
        }
        return found;
    }

    @Override
    View firstFocus() {
        View t = lastFocusedPkg != null ? findTile(lastFocusedPkg) : null;
        return t != null ? t : firstTile();
    }
}
