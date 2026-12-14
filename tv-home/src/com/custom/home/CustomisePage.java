package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings, laid out like the design mockup's customisation mode: a glass panel on the left,
 * Home itself shrunk into a live preview on the right (Home draws it; this page leaves the space
 * clear), and pictures of the choices under the preview.
 *
 * The panel lists the groups. OK or Right on a group slides the panel over to that group's
 * settings, each one a row of choices. Moving along a row tries each choice in the preview after
 * a moment's pause; OK keeps one at once. Back (or Left from a row's first choice) slides back
 * to the groups.
 */
final class CustomisePage extends Page {

    interface Listener {
        void choose(View row, String title, List<OptionsMenu.Item> items, int focus);
        void customiseAction(String action);
    }

    static final String ACTION_TV_SETTINGS = "All TV settings";

    // Where Home's live preview sits (dp on the 960 x 540 screen), shared with HomeActivity.
    static final float PREVIEW_X = 326, PREVIEW_Y = 50, PREVIEW_W = 576, PREVIEW_H = 324;

    /** Groups in the order of the mockup: wallpaper, widgets, clock, dock, look, night, art, people. */
    private static final int[] ORDER = {0, 3, 1, 2, 4, 5, 6, 7};

    /** How long focus rests on a choice before the preview tries it. */
    private static final long TRY_AFTER_MS = 320;

    private final Listener listener;
    private final List<Row> rows = new ArrayList<>();
    private final LinearLayout list, groupPane, detailPane, detailBody;
    private final TextView detailTitle, keys;
    private final Glide.Vertical detailScroll;
    private final List<OptRow> optRows = new ArrayList<>();
    private final List<View> actionButtons = new ArrayList<>();
    private final LinearLayout strip;
    private final TextView stripTitle, stripHint;
    private final Photos photos;
    private final List<Bitmap> thumbs = new ArrayList<>();

    /** 0: in the group list, 1: in a group's settings. */
    private int level;
    private Row active;
    /** The option whose pictures the strip shows (null: none). */
    private Prefs.Option stripOption;
    private Runnable pendingTry;
    /** True while the panel is rebuilt: focus passing through the list then means nothing. */
    private boolean rebuilding;

    // ---------------------------------------------------------------- group rows

    private final class Row extends Page.NoOverlap {
        final Prefs.Section section;   // null for "All TV settings"
        final TextView name, value;
        final GradientDrawable bg = new GradientDrawable();

        Row(Context c, Prefs.Section section) {
            super(c);
            this.section = section;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(12.5f), 0, Ui.dp(12.5f), 0);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(11.5f));
            setBackground(bg);
            name = new TextView(c);
            name.setText(section != null ? title(section) : ACTION_TV_SETTINGS);
            Ui.text(name, 11, 500, Ui.INK);
            name.setSingleLine(true);
            value = new TextView(c);
            Ui.text(value, 9.6f, 450, 0xA6FFFFFF);
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setGravity(Gravity.END);
            addView(name, new LayoutParams(-2, -2));
            LayoutParams vlp = new LayoutParams(0, -2, 1f);
            vlp.leftMargin = Ui.dp(10);
            addView(value, vlp);
            TextView chevron = new TextView(c);
            chevron.setText("›");
            Ui.text(chevron, 13, 500, 0x80FFFFFF);
            chevron.setPadding(Ui.dp(8), 0, 0, Ui.dp(1));
            addView(chevron);
            setOnFocusChangeListener((v, has) -> {
                paintState();
                chevron.setTextColor(has ? 0x99111111 : 0x80FFFFFF);
                if (has && !rebuilding) {
                    active = this;
                    previewGroup();
                }
            });
            setOnClickListener(v -> open());
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                int i = rows.indexOf(this);
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_RIGHT: open(); return true;
                    case KeyEvent.KEYCODE_DPAD_LEFT: return true;
                    case KeyEvent.KEYCODE_DPAD_UP:
                        if (i > 0) rows.get(i - 1).requestFocus();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        if (i < rows.size() - 1) rows.get(i + 1).requestFocus();
                        return true;
                }
                return false;
            });
            paintState();
        }

        void paintState() {
            boolean f = isFocused();
            bg.setColor(f ? 0xFFFFFFFF : 0x12FFFFFF);
            name.setTextColor(f ? 0xFF111111 : Ui.INK);
            value.setTextColor(f ? 0x99111111 : 0xA6FFFFFF);
        }

        void paint() {
            value.setText(summary(getContext(), section));
        }

        void open() {
            if (section == null) { listener.customiseAction(ACTION_TV_SETTINGS); return; }
            active = this;
            openGroup();
        }
    }

    private static String title(Prefs.Section s) {
        return s.title.equals("People") ? "Profiles" : s.title;
    }

    /** The grey text on a row: what the group is set to now. */
    private static String summary(Context c, Prefs.Section s) {
        if (s == null) return "Picture, sound, network";
        if (s.title.equals("People")) {
            StringBuilder b = new StringBuilder();
            for (Prefs.Profile p : Prefs.profiles(c)) b.append(b.length() == 0 ? "" : ", ").append(p.name);
            return b.length() == 0 ? "Just you" : b.toString();
        }
        if (s.title.equals("Widgets")) {
            if (Prefs.is(c, Prefs.WIDGETS_ON, "off")) return "Hidden";
            return Widgets.chosen(c).size() + " of " + Widgets.MAX;
        }
        if (s.options.length > 0 && s.options[0] == Prefs.WP_SET) {
            // Say what is really on screen: a live wallpaper or one chosen photo outranks the set.
            if (!Prefs.is(c, Prefs.WP_VIDEO, "off")) return "Live · " + Prefs.label(c, Prefs.WP_VIDEO);
            if (Prefs.pinnedPhoto(c) != null) return "One photo · " + Prefs.label(c, Prefs.WP_VIDEO_Q);
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(2, s.options.length); i++) {
            if (b.length() > 0) b.append(" · ");
            b.append(Prefs.label(c, s.options[i]));
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- a setting: label and a row of choices

    private final class OptRow extends Page.NoOverlap {
        final Prefs.Option option;
        final List<Chip> chips = new ArrayList<>();
        final Glide.Horizontal scroll;

        OptRow(Context c, Prefs.Option o) {
            super(c);
            option = o;
            setOrientation(VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);
            TextView label = new TextView(c);
            label.setText(o.label);
            Ui.text(label, 9.6f, 500, 0x99FFFFFF);
            label.setPadding(Ui.dp(2), 0, 0, Ui.dp(6));
            addView(label);
            scroll = new Glide.Horizontal(c);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(OVER_SCROLL_NEVER);
            scroll.setHorizontalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength(Ui.dp(18));   // also keeps a margin beside the choice in focus
            LinearLayout line = new NoOverlap(c);
            line.setOrientation(HORIZONTAL);
            for (int i = 0; i < o.values.length; i++) {
                Chip chip = new Chip(c, this, i);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(28));
                if (i > 0) lp.leftMargin = Ui.dp(6);
                line.addView(chip, lp);
                chips.add(chip);
            }
            scroll.addView(line);
            addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        }

        Chip current() {
            String v = Prefs.get(getContext(), option);
            for (Chip ch : chips) if (ch.value().equals(v)) return ch;
            return chips.get(0);
        }

        void paintAll() { for (Chip ch : chips) ch.paint(); }
    }

    private final class Chip extends TextView {
        final OptRow row;
        final int index;
        final GradientDrawable bg = new GradientDrawable();

        Chip(Context c, OptRow row, int index) {
            super(c);
            this.row = row;
            this.index = index;
            setText(row.option.labels[index]);
            Ui.text(this, 10.5f, 500, Ui.INK);
            setSingleLine(true);
            setGravity(Gravity.CENTER);
            setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            setFocusable(true);
            setClickable(true);
            bg.setCornerRadius(Ui.dp(14));
            setBackground(bg);
            setOnFocusChangeListener((v, has) -> {
                paint();
                if (has) onChipFocus(this);
                else if (pendingTry != null) { removeCallbacks(pendingTry); pendingTry = null; }
            });
            setOnClickListener(v -> {
                cancelTry();
                apply(this, true);
            });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        if (index > 0) row.chips.get(index - 1).requestFocus();
                        else back();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        if (index < row.chips.size() - 1) row.chips.get(index + 1).requestFocus();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_UP:
                        moveRow(optRows.indexOf(row), -1);
                        return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        moveRow(optRows.indexOf(row), 1);
                        return true;
                }
                return false;
            });
            paint();
        }

        String value() { return row.option.values[index]; }

        boolean chosen() { return Prefs.get(getContext(), row.option).equals(value()); }

        void paint() {
            boolean f = isFocused(), on = chosen();
            bg.setColor(f ? 0xFFFFFFFF : on ? 0x40FFFFFF : 0x14FFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(on && !f ? 1f : 0.6f)), f ? 0xFFFFFFFF : on ? 0xB3FFFFFF : 0x1FFFFFFF);
            setTextColor(f ? 0xFF111111 : on ? Ui.INK : 0xCCFFFFFF);
            setTypeface(Ui.inter(getContext(), on || f ? 650 : 450, false));
        }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** A full-width button at the end of a group, for things that open another page. */
    private View actionButton(Context c, String action) {
        final TextView b = new TextView(c);
        b.setText(action + "  ›");
        Ui.text(b, 10.5f, 550, Ui.INK);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.dp(12.5f), 0, Ui.dp(12.5f), 0);
        b.setFocusable(true);
        b.setClickable(true);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(11.5f));
        b.setBackground(bg);
        Runnable paint = () -> {
            boolean f = b.isFocused();
            bg.setColor(f ? 0xFFFFFFFF : 0x14FFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), f ? 0xFFFFFFFF : 0x1FFFFFFF);
            b.setTextColor(f ? 0xFF111111 : Ui.INK);
        };
        paint.run();
        b.setOnFocusChangeListener((v, has) -> {
            paint.run();
            if (has) {
                setStripOption(null);
                stripTitle.setText(title(active.section) + "  ›  " + action);
                stripNote.setText(Prefs.ACTION_GALLERY.equals(action)
                        ? VideoWall.clips(getContext()).size() + " live wallpapers in 4K, most at 60 fps, and every photo, in one place."
                        : "");
                stripHint.setText("OK to open");
            }
        });
        b.setOnClickListener(v -> listener.customiseAction(action));
        b.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            int i = optRows.size() + actionButtons.indexOf(b);
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: back(); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: return true;
                case KeyEvent.KEYCODE_DPAD_UP: moveRow(i, -1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: moveRow(i, 1); return true;
            }
            return false;
        });
        return b;
    }

    /** Up or down from row i (setting rows first, then the buttons). */
    private void moveRow(int i, int dir) {
        int j = i + dir, n = optRows.size() + actionButtons.size();
        if (j < 0 || j >= n) return;
        if (j < optRows.size()) optRows.get(j).current().requestFocus();
        else actionButtons.get(j - optRows.size()).requestFocus();
    }

    // ---------------------------------------------------------------- picture cards under the preview

    /** A picture of one choice under the preview; lit while that choice is the one in focus. */
    private final class Card extends FrameLayout {
        final GradientDrawable fill = new GradientDrawable(), ring = new GradientDrawable();

        Card(Context c) {
            super(c);
            setClipChildren(false);
            fill.setCornerRadius(Ui.dp(11.5f));
            fill.setColor(0x1AFFFFFF);
            setBackground(fill);
            ring.setCornerRadius(Ui.dp(13.5f));
            ring.setStroke(Ui.dp(2.2f), 0xFFFFFFFF);
            ring.setColor(0);
            ring.setAlpha(0);
            setForeground(ring);
        }

        void lit(boolean on) {
            ring.setAlpha(on ? 255 : 0);
            animate().scaleX(on ? 1.06f : 1f).scaleY(on ? 1.06f : 1f).translationY(on ? -Ui.dp(3) : 0)
                    .setDuration(on ? 240 : 160).setInterpolator(EASE).start();
        }
    }

    private Glide.Horizontal stripScroll;
    private static final float STRIP_PAD = 12;
    private TextView stripNote;

    CustomisePage(Context c, Page.Host host, Listener listener) {
        super(c, host, "Customise");
        this.listener = listener;
        photos = new Photos(c);
        header.setVisibility(GONE);
        glassBg.setVisibility(GONE);   // Home shows through: the preview is the real thing
        content.setPadding(0, 0, 0, 0);

        FrameLayout frame = new FrameLayout(c);
        frame.setClipChildren(false);
        frame.setClipToPadding(false);
        content.addView(frame, new LinearLayout.LayoutParams(-1, -1));

        // Left: the glass panel, with the groups or one group's settings.
        FrameLayout side = new FrameLayout(c);
        side.addView(new GlassView(c, 0, GlassView.DARK), new LayoutParams(-1, -1));
        View edge = new View(c);
        edge.setBackgroundColor(0x33FFFFFF);
        side.addView(edge, new LayoutParams(Math.max(1, Ui.dp(0.6f)), -1, Gravity.END));
        LinearLayout col = new NoOverlap(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(21), Ui.dp(32), Ui.dp(21), Ui.dp(20));
        FrameLayout panes = new FrameLayout(c);
        panes.setClipChildren(false);
        col.addView(panes, new LinearLayout.LayoutParams(-1, 0, 1f));

        groupPane = new NoOverlap(c);
        groupPane.setOrientation(LinearLayout.VERTICAL);
        TextView h = new TextView(c);
        h.setText("Customise");
        Ui.text(h, 18, 300, Ui.INK);
        h.setLetterSpacing(-0.01f);
        groupPane.addView(h);
        TextView sub = new TextView(c);
        sub.setText("Changes show in the preview at once");
        Ui.text(sub, 9.6f, 400, 0x99FFFFFF);
        sub.setPadding(0, Ui.dp(3), 0, Ui.dp(12));
        groupPane.addView(sub);
        list = new NoOverlap(c);
        list.setOrientation(LinearLayout.VERTICAL);
        groupPane.addView(list);
        panes.addView(groupPane, new LayoutParams(-1, -1));

        detailPane = new NoOverlap(c);
        detailPane.setOrientation(LinearLayout.VERTICAL);
        detailPane.setVisibility(GONE);
        detailTitle = new TextView(c);
        Ui.text(detailTitle, 18, 300, Ui.INK);
        detailPane.addView(detailTitle);
        TextView dsub = new TextView(c);
        dsub.setText("Move along a row to try each choice");
        Ui.text(dsub, 9.6f, 400, 0x99FFFFFF);
        dsub.setPadding(0, Ui.dp(3), 0, Ui.dp(8));
        detailPane.addView(dsub);
        detailScroll = new Glide.Vertical(c);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        detailScroll.setVerticalFadingEdgeEnabled(true);
        detailScroll.setFadingEdgeLength(Ui.dp(16));
        detailBody = new NoOverlap(c);
        detailBody.setOrientation(LinearLayout.VERTICAL);
        detailBody.setPadding(0, Ui.dp(8), 0, Ui.dp(12));
        detailScroll.addView(detailBody, new LayoutParams(-1, -2));
        detailPane.addView(detailScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        panes.addView(detailPane, new LayoutParams(-1, -1));

        keys = new TextView(c);
        Ui.text(keys, 9.6f, 400, 0x80FFFFFF);
        keys.setPadding(0, Ui.dp(8), 0, 0);
        col.addView(keys);
        side.addView(col, new LayoutParams(-1, -1));
        frame.addView(side, new LayoutParams(Ui.dp(288), -1));

        // A thin frame around Home's live preview.
        View outline = new View(c);
        GradientDrawable o = new GradientDrawable();
        o.setCornerRadius(Ui.dp(11.5f));
        o.setStroke(Math.max(1, Ui.dp(0.8f)), 0x66FFFFFF);
        o.setColor(0);
        outline.setBackground(o);
        LayoutParams olp = new LayoutParams(Ui.dp(PREVIEW_W), Ui.dp(PREVIEW_H));
        olp.leftMargin = Ui.dp(PREVIEW_X);
        olp.topMargin = Ui.dp(PREVIEW_Y);
        frame.addView(outline, olp);

        // Under the preview: what is being changed, then pictures of the choices.
        LinearLayout below = new NoOverlap(c);
        below.setOrientation(LinearLayout.VERTICAL);
        below.setClipChildren(false);
        below.setClipToPadding(false);
        LinearLayout head = new NoOverlap(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.BOTTOM);
        stripTitle = new TextView(c);
        Ui.text(stripTitle, 12, 500, Ui.INK);
        stripHint = new TextView(c);
        Ui.text(stripHint, 9.6f, 400, 0x99FFFFFF);
        stripHint.setPadding(Ui.dp(10), 0, 0, Ui.dp(1));
        head.addView(stripTitle);
        head.addView(stripHint);
        below.addView(head);
        strip = new NoOverlap(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);
        // Long rows of choices (12 videos, 8 photo sets) scroll to keep the one in focus in view.
        stripScroll = new Glide.Horizontal(c);
        stripScroll.followFocus = false;
        stripScroll.setHorizontalScrollBarEnabled(false);
        stripScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        stripScroll.setHorizontalFadingEdgeEnabled(true);
        stripScroll.setFadingEdgeLength(Ui.dp(22));
        stripScroll.setClipToPadding(false);
        stripScroll.setClipChildren(false);   // the frame around it does the clipping
        // Room for the lit card (it grows a little) and its tick, on every side.
        stripScroll.setPadding(Ui.dp(STRIP_PAD), Ui.dp(9), Ui.dp(STRIP_PAD), Ui.dp(4));
        stripScroll.addView(strip, new LayoutParams(-2, Ui.dp(74)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(PREVIEW_W + 2 * STRIP_PAD), Ui.dp(87));
        slp.topMargin = Ui.dp(1);
        slp.leftMargin = -Ui.dp(STRIP_PAD);   // the cards still line up with the preview's edges
        // Its own frame clips the strip to the preview's width (the column around it doesn't clip,
        // so lit cards can grow); the padding above leaves room for the lit card and its tick.
        FrameLayout stripClip = new FrameLayout(c);
        stripClip.setClipChildren(true);
        stripClip.addView(stripScroll, new LayoutParams(-1, -1));
        below.addView(stripClip, slp);
        stripNote = new TextView(c);
        Ui.text(stripNote, 9.6f, 400, 0x99FFFFFF);
        stripNote.setPadding(0, Ui.dp(6), 0, 0);
        stripNote.setMaxLines(2);
        below.addView(stripNote);
        LayoutParams blp = new LayoutParams(Ui.dp(PREVIEW_W), -2);
        blp.leftMargin = Ui.dp(PREVIEW_X);
        blp.topMargin = Ui.dp(PREVIEW_Y + PREVIEW_H + 16);
        frame.addView(below, blp);

        for (int si : ORDER) addRow(new Row(c, Prefs.SECTIONS[si]));
        addRow(new Row(c, null));
        active = rows.get(0);
        paint();
    }

    private void addRow(Row r) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(31));
        if (!rows.isEmpty()) lp.topMargin = Ui.dp(6.7f);
        list.addView(r, lp);
        rows.add(r);
    }

    @Override
    void build() {
        paint();
    }

    /** Refresh summaries, which choice is in use, and the pictures (after a change made anywhere). */
    void paint() {
        for (Row r : rows) { r.paint(); r.paintState(); }
        for (OptRow r : optRows) r.paintAll();
        keys.setText(level == 0 ? "OK to open  ·  Back to finish" : "← → try  ·  OK keep  ·  Back for all settings");
        if (level == 0) previewGroup();
        else refreshStripMarks();
    }

    // ---------------------------------------------------------------- level 0: the groups

    /** Under the preview, the focused group's settings as they are now. */
    private final java.util.Map<Prefs.Section, List<Card>> groupCards = new java.util.HashMap<>();
    private final java.util.Map<Prefs.Section, List<TextView>> groupValues = new java.util.HashMap<>();

    private void previewGroup() {
        if (level != 0 || active == null) return;
        Context c = getContext();
        setStripOption(null);
        Prefs.Section s = active.section;
        if (s == null) {
            stripTitle.setText(ACTION_TV_SETTINGS);
            stripHint.setText("The TV's own picture, sound and network settings");
            stripNote.setText("");
            return;
        }
        stripNote.setText(groupNote(s));
        stripTitle.setText(title(s));
        stripHint.setText("OK to change");
        int n = s.options.length + s.actions.length;
        // Speed: each group's cards are built once and reused, with only their values refreshed,
        // so moving through the list doesn't create views on every step.
        List<Card> cached = groupCards.get(s);
        if (cached != null) {
            List<TextView> values = groupValues.get(s);
            for (int i = 0; i < values.size(); i++) {
                String v = Prefs.label(c, s.options[i]);
                if (!v.contentEquals(values.get(i).getText())) values.get(i).setText(v);
            }
            for (Card card : cached) addCard(card, n);
            return;
        }
        cached = new ArrayList<>();
        List<TextView> values = new ArrayList<>();
        groupCards.put(s, cached);
        groupValues.put(s, values);
        for (Prefs.Option o : s.options) {
            Card card = new Card(c);
            LinearLayout t = new NoOverlap(c);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.BOTTOM);
            t.setPadding(Ui.dp(11), Ui.dp(9), Ui.dp(11), Ui.dp(10));
            TextView label = new TextView(c);
            label.setText(o.label);
            Ui.text(label, 9.6f, 450, 0xB3FFFFFF);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            TextView value = new TextView(c);
            value.setText(Prefs.label(c, o));
            Ui.text(value, 11.5f, 550, Ui.INK);
            value.setMaxLines(2);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setPadding(0, Ui.dp(3), 0, 0);
            t.addView(label);
            t.addView(value);
            card.addView(t, new LayoutParams(-1, -1));
            addCard(card, n);
            cached.add(card);
            values.add(value);
        }
        for (String a : s.actions) {
            Card card = new Card(c);
            TextView t = new TextView(c);
            t.setText(a + "  ›");
            Ui.text(t, 11, 550, Ui.INK);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
            card.addView(t, new LayoutParams(-1, -1));
            addCard(card, n);
            cached.add(card);
        }
    }

    // ---------------------------------------------------------------- level 1: one group's settings

    private void openGroup() {
        Context c = getContext();
        Prefs.Section s = active.section;
        level = 1;
        detailTitle.setText("‹  " + title(s));
        detailBody.removeAllViews();
        optRows.clear();
        actionButtons.clear();
        for (Prefs.Option o : s.options) {
            OptRow r = new OptRow(c, o);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (!optRows.isEmpty()) lp.topMargin = Ui.dp(13);
            detailBody.addView(r, lp);
            optRows.add(r);
        }
        for (String a : s.actions) {
            View b = actionButton(c, a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(31));
            lp.topMargin = Ui.dp(optRows.isEmpty() && actionButtons.isEmpty() ? 0 : 13);
            detailBody.addView(b, lp);
            actionButtons.add(b);
        }
        detailScroll.scrollTo(0, 0);
        slide(groupPane, detailPane, 1);
        keys.setText("← → try  ·  OK keep  ·  Back for all settings");
        rebuilding = true;
        if (!optRows.isEmpty()) {
            OptRow first = optRows.get(0);
            Chip cur = first.current();
            cur.requestFocus();
            // Put the chosen choice in view without a glide on the way in.
            first.scroll.post(() -> first.scroll.scrollTo(Math.max(0, cur.getLeft() - Ui.dp(18)), 0));
        } else if (!actionButtons.isEmpty()) {
            actionButtons.get(0).requestFocus();
        }
        rebuilding = false;
    }

    /** Swap the panel's two panes with a short slide. dir 1: forward (in to a group). */
    private void slide(View out, View in, int dir) {
        float d = Ui.dp(22) * dir;
        out.animate().cancel();
        in.animate().cancel();
        out.animate().alpha(0f).translationX(-d).setDuration(140).setInterpolator(EASE)
                .withEndAction(() -> { out.setVisibility(GONE); out.setTranslationX(0); }).start();
        in.setVisibility(VISIBLE);
        in.setAlpha(0f);
        in.setTranslationX(d);
        in.animate().alpha(1f).translationX(0).setStartDelay(60).setDuration(260).setInterpolator(EASE).start();
    }

    private static boolean okOnly(Prefs.Option o) {
        // These restart Home or change the TV itself: only on OK, never just by passing over.
        // A video is downloaded when chosen, so passing over the list must not fetch them all.
        return o == Prefs.TEXT || o == Prefs.ART_SAVER || o == Prefs.WP_VIDEO || o == Prefs.WP_VIDEO_Q;
    }

    private void onChipFocus(Chip ch) {
        if (rebuilding && level != 1) return;
        Prefs.Option o = ch.row.option;
        stripTitle.setText(title(active.section) + "  ›  " + o.label);
        stripHint.setText(okOnly(o) ? "OK to choose" : ch.chosen() ? "In use" : "Trying it in a moment · OK to keep");
        setStripOption(o);
        stripNote.setText(note(getContext(), o));
        refreshStripMarks();
        cancelTry();
        if (!okOnly(o) && !ch.chosen()) {
            pendingTry = () -> { pendingTry = null; if (ch.isFocused()) apply(ch, false); };
            postDelayed(pendingTry, TRY_AFTER_MS);
        }
    }

    private void cancelTry() {
        if (pendingTry != null) { removeCallbacks(pendingTry); pendingTry = null; }
    }

    private void apply(Chip ch, boolean ok) {
        Context c = getContext();
        if (ch.row.option == Prefs.WP_SET) {   // a set of photos replaces one chosen photo or a video
            Prefs.pinPhoto(c, null);
            Prefs.set(c, Prefs.WP_VIDEO, "off");
        }
        if (!ch.chosen()) Prefs.set(c, ch.row.option, ch.value());   // Home applies it, so the preview changes
        if (ok) Sounds.pop();
        ch.row.paintAll();
        for (Row r : rows) r.paint();
        if (ch.isFocused()) stripHint.setText("In use");
        refreshStripMarks();
    }

    /** One line on what a group holds, under its summary cards. */
    private static String groupNote(Prefs.Section s) {
        switch (s.title) {
            case "Wallpaper": return "Open the gallery for live wallpapers and photos, or let a set of photos change by itself.";
            case "Clock": return "Style, size and colour of the clock, and the line under it.";
            case "Dock": return "Your favourite apps along the bottom of Home.";
            case "Widgets": return "The cards on the right of Home, in three sizes.";
            case "Look and sound": return "Glass style, glow, text size and the sounds as you move.";
            case "Night": return "A warm tint that is easier on the eyes after dark.";
            case "Art mode": return "Full-screen photos when the TV is idle.";
            case "People": return "Who's watching: each person keeps their own Home.";
            default: return "";
        }
    }

    /** One line on what a setting does, under its choices. */
    static String note(Context c, Prefs.Option o) {
        if (o == Prefs.WP_SET) return "Photos are 3840 × 2160. Follow time of day changes the set with dawn, day, dusk and night.";
        if (o == Prefs.WP_VIDEO) {
            int r = VideoWall.ready, t = VideoWall.total;
            return "A moving wallpaper that loops silently and plays on the TV's video hardware."
                    + (t > 0 && r < t ? "  Getting them ready: " + r + " of " + t + "." : "  All are on the TV, ready to play.");
        }
        if (o == Prefs.WP_VIDEO_Q) return "4K plays the full 3840 × 2160 clip. HD uses a quarter of the storage and the TV scales it up.";
        if (o == Prefs.ART_NIGHT) return "Normal keeps photos at full brightness. Warm and dim tints them amber and lowers them to about half from late evening until 6:00.";
        if (o == Prefs.WP_EVERY) return "How often a new photo fades in.";
        if (o == Prefs.WP_MOTION) return "Each new photo settles in with a slow zoom, or appears still.";
        if (o == Prefs.CLOCK) return "The clock at the top left of Home.";
        if (o == Prefs.CLOCK_SIZE) return "Small leaves more of the wallpaper in view.";
        if (o == Prefs.CLOCK_COLOUR) return "A soft tint for the clock and date.";
        if (o == Prefs.CLOCK_24) return "Like the TV follows the TV's own time settings.";
        if (o == Prefs.DATE || o == Prefs.GREETING) return "The line under the clock.";
        if (o == Prefs.DOCK_SIZE) return "Compact fits more apps in a row.";
        if (o == Prefs.FOCUS_TEXT) return "The app name and hint above the dock while you move along it.";
        if (o == Prefs.WIDGET_SIZE) return "Large is easier to read from across the room.";
        if (o == Prefs.WIDGETS_ON) return "The cards on the right of Home. Choose which ones with Choose widgets.";
        if (o == Prefs.GLASS) return "How panels and widgets look over the wallpaper. Solid is lightest for the TV.";
        if (o == Prefs.GLOW) return "A soft light from the app in focus.";
        if (o == Prefs.TEXT) return "Larger text across Home and the menus. Home restarts to apply it.";
        if (o == Prefs.SOUNDS) return "The sound as you move around.";
        if (o == Prefs.MOTION) return "Reduced turns off zooms and slides.";
        if (o == Prefs.EYE || o == Prefs.EYE_WARMTH) return "A warm tint that is easier on the eyes at night.";
        if (o.key.startsWith("art_")) return "Art mode shows photos full screen when the TV is idle.";
        return "";
    }

    /** Show pictures of one option's choices under the preview (null: none). */
    private void setStripOption(Prefs.Option o) {
        if (o == stripOption && o != null) return;
        clearStrip();
        stripOption = o;
        if (o == null) return;
        for (int i = 0; i < o.values.length; i++) {
            Card card = new Card(getContext());
            String v = o.values[i], l = o.labels[i];
            if (o == Prefs.CLOCK) clockChoice(card, v, l);
            else if (o == Prefs.WP_SET || o == Prefs.ART_SET) photoChoice(card, v, l);
            else if (o == Prefs.WP_VIDEO) videoChoice(card, v, l);
            else if (o == Prefs.GLASS) glassChoice(card, v, l);
            else if (o == Prefs.CLOCK_COLOUR) colourChoice(card, v, l);
            else if (o == Prefs.CLOCK_SIZE || o == Prefs.WIDGET_SIZE || o == Prefs.DOCK_SIZE) sizeChoice(card, o, v, l);
            else textChoice(card, l);
            addCard(card, o.values.length);
        }
        stripScroll.scrollTo(0, 0);
    }

    /** Light the picture of the choice in focus; tick the one in use. */
    private void refreshStripMarks() {
        if (stripOption == null) return;
        View f = findFocus();
        String focused = f instanceof Chip && ((Chip) f).row.option == stripOption ? ((Chip) f).value() : null;
        String cur = Prefs.get(getContext(), stripOption);
        for (int i = 0; i < strip.getChildCount() && i < stripOption.values.length; i++) {
            Card card = (Card) strip.getChildAt(i);
            String v = stripOption.values[i];
            card.lit(v.equals(focused));
            if (v.equals(focused)) {
                final Card lit = card;
                lit.post(() -> stripScroll.glide.reveal(lit.getLeft(), lit.getRight(),
                        stripScroll.getWidth() - stripScroll.getPaddingLeft() - stripScroll.getPaddingRight(), Ui.dp(40)));
            }
            View t = card.findViewWithTag("tick");
            if (v.equals(cur) && t == null) {
                View tk = tick(getContext());
                tk.setTag("tick");
                card.addView(tk, new LayoutParams(Ui.dp(16), Ui.dp(16), Gravity.TOP | Gravity.END));
            } else if (!v.equals(cur) && t != null) {
                card.removeView(t);
            }
        }
    }

    /** A photo from the collection behind the choice's name. */
    private void photoChoice(Card card, String set, String label) {
        Context c = getContext();
        final ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setClipToOutline(true);
        img.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline out) {
                out.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(11.5f));
            }
        });
        card.addView(img, new LayoutParams(-1, -1));
        View shade = new View(c);
        GradientDrawable sh = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x99000000, 0});
        sh.setCornerRadii(new float[]{0, 0, 0, 0, Ui.dp(11.5f), Ui.dp(11.5f), Ui.dp(11.5f), Ui.dp(11.5f)});
        shade.setBackground(sh);
        card.addView(shade, new LayoutParams(-1, Ui.dp(34), Gravity.BOTTOM));
        TextView t = new TextView(c);
        t.setText(label);
        Ui.text(t, 9.6f, 550, Ui.INK);
        t.setShadowLayer(Ui.dp(3), 0, Ui.dp(1), 0xCC000000);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams tlp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        tlp.leftMargin = Ui.dp(7);
        tlp.bottomMargin = Ui.dp(5);
        card.addView(t, tlp);
        final java.io.File mine = set.equals("mine") ? firstPhoneFile(c) : null;
        final Photos.Photo p = set.equals("mine") ? null : photos.sample(set);
        if (mine == null && p == null) {
            card.fill.setColors(new int[]{0xFF5FB79A, 0xFF1F4F47});
            return;
        }
        final Context app = c.getApplicationContext();
        Store.BG.execute(() -> {
            final Bitmap b = mine != null ? Photos.decodeFile(mine, true) : Photos.decode(app, p.id, 16, Bitmap.Config.ARGB_8888);
            if (b == null) return;
            Store.UI.post(() -> {
                if (!open || !img.isAttachedToWindow()) { b.recycle(); return; }
                thumbs.add(b);
                img.setImageBitmap(b);
                img.setAlpha(0f);
                img.animate().alpha(1f).setDuration(220).start();
            });
        });
    }

    /** A full-bleed picture with the choice's name over a shade at the bottom. */
    private ImageView picture(Card card, String label) {
        Context c = getContext();
        final ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setClipToOutline(true);
        img.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline out) {
                out.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(11.5f));
            }
        });
        card.addView(img, new LayoutParams(-1, -1));
        View shade = new View(c);
        GradientDrawable sh = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x99000000, 0});
        sh.setCornerRadii(new float[]{0, 0, 0, 0, Ui.dp(11.5f), Ui.dp(11.5f), Ui.dp(11.5f), Ui.dp(11.5f)});
        shade.setBackground(sh);
        card.addView(shade, new LayoutParams(-1, Ui.dp(34), Gravity.BOTTOM));
        TextView t = new TextView(c);
        t.setText(label);
        Ui.text(t, 9.6f, 550, Ui.INK);
        t.setShadowLayer(Ui.dp(3), 0, Ui.dp(1), 0xCC000000);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams tlp = new LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        tlp.leftMargin = Ui.dp(7);
        tlp.rightMargin = Ui.dp(5);
        tlp.bottomMargin = Ui.dp(5);
        card.addView(t, tlp);
        return img;
    }

    /** Load a thumbnail off the main thread and fade it in. */
    private void load(final ImageView img, final java.util.concurrent.Callable<Bitmap> job) {
        Store.BG.execute(() -> {
            Bitmap got = null;
            try { got = job.call(); } catch (Exception ignored) { }
            final Bitmap b = got;
            if (b == null) return;
            Store.UI.post(() -> {
                if (!open || !img.isAttachedToWindow()) { b.recycle(); return; }
                thumbs.add(b);
                img.setImageBitmap(b);
                img.setAlpha(0f);
                img.animate().alpha(1f).setDuration(220).start();
            });
        });
    }

    /** A small label in a dark pill on a card's top-left corner ("4K", "Getting ready"). */
    private void badge(Card card, String text) {
        TextView b = new TextView(getContext());
        b.setText(text);
        Ui.text(b, 7.7f, 650, Ui.INK);
        b.setPadding(Ui.dp(5), Ui.dp(1.5f), Ui.dp(5), Ui.dp(1.5f));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(99));
        g.setColor(0x99000000);
        b.setBackground(g);
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.leftMargin = Ui.dp(6);
        lp.topMargin = Ui.dp(6);
        card.addView(b, lp);
    }

    /** A video wallpaper: its first frame, with its quality, or that it is still on its way. */
    private void videoChoice(Card card, String id, String label) {
        Context c = getContext();
        final Context app = c.getApplicationContext();
        if (id.equals("off")) {
            ImageView img = picture(card, "Photos");
            final Photos.Photo p = photos.sample(Prefs.get(c, Prefs.WP_SET));
            if (p != null) load(img, () -> Photos.decode(app, p.id, 16, Bitmap.Config.ARGB_8888));
            return;
        }
        final VideoWall.Clip k = VideoWall.find(c, id);
        ImageView img = picture(card, label);
        if (k == null) return;
        load(img, () -> VideoWall.poster(app, k, 4));
        badge(card, VideoWall.have(app, k) ? (VideoWall.uhd(app) ? "4K" : "HD") + " · " + k.fps + " fps" : "Getting ready");
    }

    /** A glass style: a small panel drawn the way that style draws widgets, over a photo. */
    private void glassChoice(Card card, final String style, String label) {
        Context c = getContext();
        final Context app = c.getApplicationContext();
        ImageView img = picture(card, label);
        final Photos.Photo p = photos.sample(Prefs.get(c, Prefs.WP_SET));
        if (p != null) load(img, () -> Photos.decode(app, p.id, 16, Bitmap.Config.ARGB_8888));
        Widget.Draw d = new Widget.Draw(c, (cv, w, h, paint) -> {
            float l = w * 0.2f, t = h * 0.14f, r = w * 0.8f, b = h * 0.62f, rad = Ui.dp(6);
            android.graphics.RectF box = new android.graphics.RectF(l, t, r, b);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            switch (style) {
                case "frosted": paint.setColor(0x59D8DEE8); break;
                case "liquid": paint.setColor(0x1FFFFFFF); break;
                case "clear": paint.setColor(0x14FFFFFF); break;
                case "solid": paint.setColor(0xF2232633); break;
                default:
                    paint.setShader(new android.graphics.LinearGradient(0, t, 0, b, 0xFF4A5068, 0xFF1B1E2C, android.graphics.Shader.TileMode.CLAMP));
            }
            cv.drawRoundRect(box, rad, rad, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(0.8f));
            if (style.equals("liquid")) {
                paint.setColor(0xCCFFFFFF);
                cv.drawRoundRect(box, rad, rad, paint);
                paint.setColor(0x66FFFFFF);
                cv.drawLine(l + rad, t + Ui.dp(2), r - rad, t + Ui.dp(2), paint);
            } else if (style.equals("solid3d")) {
                paint.setColor(0x59FFFFFF);
                cv.drawLine(l + rad, t + Ui.dp(0.6f), r - rad, t + Ui.dp(0.6f), paint);
                paint.setColor(0x73000000);
                cv.drawLine(l + rad, b - Ui.dp(0.6f), r - rad, b - Ui.dp(0.6f), paint);
            } else if (!style.equals("solid")) {
                paint.setColor(style.equals("clear") ? 0x40FFFFFF : 0x4DFFFFFF);
                cv.drawRoundRect(box, rad, rad, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE6FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(l + Ui.dp(5), t + Ui.dp(5), l + (r - l) * 0.45f, t + Ui.dp(8)), Ui.dp(2), Ui.dp(2), paint);
            paint.setColor(0x80FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(l + Ui.dp(5), t + Ui.dp(11), l + (r - l) * 0.7f, t + Ui.dp(13.5f)), Ui.dp(2), Ui.dp(2), paint);
        });
        card.addView(d, 1, new LayoutParams(-1, -1));
    }

    /** The time drawn in one of the clock colours. */
    private void colourChoice(Card card, final String colour, final String label) {
        card.fill.setColor(0x40000000);
        final int ink = HomeActivity.clockInk(colour);
        card.addView(new Widget.Draw(getContext(), (cv, w, h, p) -> {
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(ink);
            p.setTypeface(Ui.inter(getContext(), 500, true));
            p.setTextSize(h * 0.36f);
            fit(p, "19:42", w);
            cv.drawText("19:42", w / 2f, h * 0.52f, p);
            p.setAlpha(170);
            p.setColor(0xAAFFFFFF);
            p.setTypeface(Ui.inter(getContext(), 500, false));
            p.setTextSize(Ui.dp(9.6f) * Ui.textScale);
            cv.drawText(label, w / 2f, h - Ui.dp(8), p);
        }), new LayoutParams(-1, -1));
    }

    /**
     * A sketch of Home with the part being sized (clock, widgets or dock) drawn bright at that
     * size and the rest faint, so the difference between the sizes shows at a glance.
     */
    private void sizeChoice(Card card, final Prefs.Option o, final String v, final String label) {
        card.fill.setColor(0x40000000);
        final float k = v.equals("small") || v.equals("compact") ? 0.78f : v.equals("large") ? (o == Prefs.DOCK_SIZE ? 1f : 1.24f) : 1f;
        final float dockK = o == Prefs.DOCK_SIZE ? (v.equals("compact") ? 0.8f : 1f) : 1f;
        card.addView(new Widget.Draw(getContext(), (cv, w, h, p) -> {
            float sw = h * 1.2f, sh = sw * 9 / 16f, x0 = (w - sw) / 2f, y0 = Ui.dp(7);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(0.7f));
            p.setColor(0x40FFFFFF);
            cv.drawRoundRect(new android.graphics.RectF(x0, y0, x0 + sw, y0 + sh), Ui.dp(3), Ui.dp(3), p);
            p.setStyle(Paint.Style.FILL);
            int on = 0xF2FFFFFF, off = 0x40FFFFFF;
            // Clock
            float ck = o == Prefs.CLOCK_SIZE ? k : 1f;
            p.setColor(o == Prefs.CLOCK_SIZE ? on : off);
            cv.drawRoundRect(new android.graphics.RectF(x0 + sw * 0.06f, y0 + sh * 0.1f, x0 + sw * (0.06f + 0.16f * ck), y0 + sh * (0.1f + 0.24f * ck)), 2, 2, p);
            // Widgets
            float wk = o == Prefs.WIDGET_SIZE ? k : 1f;
            p.setColor(o == Prefs.WIDGET_SIZE ? on : off);
            float ww = sw * 0.22f * wk, wh = sh * 0.2f * wk, wx = x0 + sw * 0.95f - ww;
            cv.drawRoundRect(new android.graphics.RectF(wx, y0 + sh * 0.1f, wx + ww, y0 + sh * 0.1f + wh), 3, 3, p);
            cv.drawRoundRect(new android.graphics.RectF(wx, y0 + sh * 0.14f + wh, wx + ww, y0 + sh * 0.14f + 2 * wh), 3, 3, p);
            // Dock
            p.setColor(o == Prefs.DOCK_SIZE ? on : off);
            float tile = sh * 0.13f * dockK, gap = tile * 0.3f, dy = y0 + sh * 0.92f - tile;
            for (int i = 0; i < 7; i++) {
                float tx = x0 + sw * 0.06f + i * (tile + gap);
                if (tx + tile > x0 + sw * 0.94f) break;
                cv.drawRoundRect(new android.graphics.RectF(tx, dy, tx + tile, dy + tile), 2, 2, p);
            }
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(0xAAFFFFFF);
            p.setTypeface(Ui.inter(getContext(), 500, false));
            p.setTextSize(Ui.dp(9.6f) * Ui.textScale);
            cv.drawText(label, w / 2f, h - Ui.dp(7), p);
        }), new LayoutParams(-1, -1));
    }

    private static java.io.File firstPhoneFile(Context c) {
        java.io.File[] l = PhoneServer.MyPhotos.list(c);
        return l.length == 0 ? null : l[0];
    }

    /** The clock style drawn small, as it looks on Home. */
    private void clockChoice(Card card, final String style, final String label) {
        Context c = getContext();
        card.fill.setColor(0x33000000);
        Widget.Draw d = new Widget.Draw(c, (cv, w, h, p) -> {
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setStyle(Paint.Style.FILL);
            float cx = w / 2f, cy = h * 0.42f;
            switch (style) {
                case "large":
                case "bold":
                case "outline":
                    p.setTypeface(Ui.inter(getContext(), style.equals("large") ? 200 : style.equals("bold") ? 800 : 600, true));
                    p.setTextSize(h * 0.42f);
                    if (style.equals("outline")) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(0.9f)); }
                    fit(p, "19:42", w); cv.drawText("19:42", cx, cy + h * 0.15f, p);
                    p.setStyle(Paint.Style.FILL);
                    break;
                case "minimal":
                    p.setTypeface(Ui.inter(getContext(), 300, true));
                    p.setTextSize(h * 0.26f);
                    fit(p, "19:42", w); cv.drawText("19:42", cx, cy + h * 0.09f, p);
                    break;
                case "seconds":
                    p.setTypeface(Ui.inter(getContext(), 250, true));
                    p.setTextSize(h * 0.28f);
                    fit(p, "19:42:07", w); cv.drawText("19:42:07", cx, cy + h * 0.1f, p);
                    break;
                case "stacked":
                    p.setTypeface(Ui.inter(getContext(), 600, true));
                    p.setTextSize(h * 0.26f);
                    cv.drawText("19", cx, cy - h * 0.02f, p);
                    cv.drawText("42", cx, cy + h * 0.22f, p);
                    break;
                case "analogue": {
                    float r = h * 0.27f;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Ui.dp(1));
                    p.setAlpha(150);
                    cv.drawCircle(cx, cy, r, p);
                    p.setAlpha(255);
                    p.setStrokeWidth(Ui.dp(1.6f));
                    p.setStrokeCap(Paint.Cap.ROUND);
                    cv.drawLine(cx, cy, cx + r * 0.45f, cy - r * 0.3f, p);
                    cv.drawLine(cx, cy, cx - r * 0.1f, cy - r * 0.8f, p);
                    p.setStyle(Paint.Style.FILL);
                    break;
                }
                case "words":
                    p.setTypeface(Ui.inter(getContext(), 300, false));
                    p.setTextSize(h * 0.15f);
                    cv.drawText("twenty to", cx, cy, p);
                    cv.drawText("eight", cx, cy + h * 0.17f, p);
                    break;
                default:
                    p.setAlpha(110);
                    p.setStrokeWidth(Ui.dp(1.2f));
                    cv.drawLine(cx - h * 0.18f, cy, cx + h * 0.18f, cy, p);
            }
            p.setAlpha(170);
            p.setTypeface(Ui.inter(getContext(), 500, false));
            p.setTextSize(Ui.dp(9.6f) * Ui.textScale);
            cv.drawText(label, cx, h - Ui.dp(8), p);
            p.setAlpha(255);
        });
        card.addView(d, new LayoutParams(-1, -1));
    }

    /** Shrink the text size until the text fits the card with a margin. */
    private static void fit(Paint p, String t, float w) {
        float max = w * 0.84f, tw = p.measureText(t);
        if (tw > max) p.setTextSize(p.getTextSize() * max / tw);
    }

    private void textChoice(Card card, String label) {
        TextView t = new TextView(getContext());
        t.setText(label);
        Ui.text(t, 11, 550, Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(6), 0, Ui.dp(6), 0);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(t, new LayoutParams(-1, -1));
    }

    /** A white circle with a tick: the choice in use. */
    private static View tick(Context c) {
        View v = new Widget.Draw(c, (cv, w, h, p) -> {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            cv.drawCircle(w / 2f, h / 2f, w / 2f, p);
            p.setColor(0xFF111111);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(w * 0.12f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(w * 0.28f, h * 0.52f);
            path.lineTo(w * 0.44f, h * 0.67f);
            path.lineTo(w * 0.72f, h * 0.36f);
            cv.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        });
        v.setTranslationX(Ui.dp(5));
        v.setTranslationY(-Ui.dp(5));
        return v;
    }

    private void addCard(Card card, int n) {
        float gap = n > 6 ? 9f : 11.5f;
        // Up to six fill the width; longer rows keep a picture-shaped card and scroll.
        float w = n > 6 ? 118 : Math.min(150, Math.max(56, (PREVIEW_W - gap * (n - 1)) / n));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(w), -1);
        if (strip.getChildCount() > 0) lp.leftMargin = Ui.dp(gap);
        strip.addView(card, lp);
    }

    private void clearStrip() {
        strip.removeAllViews();
        stripOption = null;
        for (Bitmap b : thumbs) b.recycle();
        thumbs.clear();
    }

    // ---------------------------------------------------------------- back and focus

    /** One level out. Returns false when already in the list (the page closes). */
    boolean back() {
        if (level == 1) {
            cancelTry();
            level = 0;
            slide(detailPane, groupPane, -1);
            active.requestFocus();
            optRows.clear();
            actionButtons.clear();
            keys.setText("OK to open  ·  Back to finish");
            previewGroup();
            return true;
        }
        return false;
    }

    @Override
    void show() {
        level = 0;
        cancelTry();
        groupPane.setVisibility(VISIBLE);
        groupPane.setAlpha(1f);
        detailPane.setVisibility(GONE);
        optRows.clear();
        actionButtons.clear();
        active = rows.get(0);
        paint();
        super.show();
    }

    @Override
    void onHidden() {
        cancelTry();
        clearStrip();
    }

    @Override
    View firstFocus() {
        if (level == 1 && !optRows.isEmpty()) return optRows.get(0).current();
        return active != null ? active : rows.get(0);
    }

    static boolean isOk(int code) { return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER; }
}
