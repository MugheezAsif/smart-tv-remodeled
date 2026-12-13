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
 * Settings, laid out like the design mockup's customisation mode: the groups of settings in a
 * glass panel on the left, Home itself shrunk into a live preview on the right (Home draws it;
 * this page leaves the space clear), and a strip of choices under the preview.
 *
 * Moving down the list shows that group's settings in the strip. Right or OK moves into the
 * strip; OK on a setting shows its choices (photos and clock styles as pictures); OK on a choice
 * applies it and the preview changes at once. Back steps out one level at a time.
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

    private final Listener listener;
    private final List<Row> rows = new ArrayList<>();
    private final LinearLayout list;
    private final LinearLayout strip;
    private final TextView stripTitle, stripHint;
    private final Photos photos;
    private final List<Bitmap> thumbs = new ArrayList<>();

    /** 0: in the list, 1: on a group's settings, 2: on one setting's choices. */
    private int level;
    private Row active;
    private Prefs.Option openOption;
    /** True while the strip is rebuilt: focus passing through the list then means nothing. */
    private boolean rebuilding;

    // ---------------------------------------------------------------- list rows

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
            setOnFocusChangeListener((v, has) -> {
                paintState();
                if (has && !rebuilding) {
                    level = 0;
                    openOption = null;
                    if (active != this || strip.getChildCount() == 0) {
                        active = this;
                        showSettings(false);
                    } else {
                        stripHint.setText(section == null ? stripHint.getText() : "Right to change");
                    }
                    for (Row r : rows) r.paintState();
                }
            });
            setOnClickListener(v -> enterStrip());
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                int i = rows.indexOf(this);
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_RIGHT: enterStrip(); return true;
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
            boolean f = isFocused(), on = !f && active == this && level > 0;
            bg.setColor(f ? 0xFFFFFFFF : on ? 0x38FFFFFF : 0x12FFFFFF);
            name.setTextColor(f ? 0xFF111111 : Ui.INK);
            value.setTextColor(f ? 0x99111111 : 0xA6FFFFFF);
        }

        void paint() {
            value.setText(summary(getContext(), section));
        }

        void enterStrip() {
            if (section == null) { listener.customiseAction(ACTION_TV_SETTINGS); return; }
            active = this;
            showSettings(true);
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
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(2, s.options.length); i++) {
            if (b.length() > 0) b.append(" · ");
            b.append(Prefs.label(c, s.options[i]));
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- strip cards

    /** A card in the strip: a setting with its value, or one choice of a setting. */
    private final class Card extends FrameLayout {
        final GradientDrawable fill = new GradientDrawable(), ring = new GradientDrawable();
        Runnable ok;

        Card(Context c) {
            super(c);
            setFocusable(true);
            setClickable(true);
            setClipChildren(false);
            fill.setCornerRadius(Ui.dp(11.5f));
            fill.setColor(0x1AFFFFFF);
            setBackground(fill);
            ring.setCornerRadius(Ui.dp(13.5f));
            ring.setStroke(Ui.dp(2.2f), 0xFFFFFFFF);
            ring.setColor(0);
            ring.setAlpha(0);
            setForeground(ring);
            setOnClickListener(v -> { if (ok != null) ok.run(); });
            setOnFocusChangeListener((v, has) -> {
                ring.setAlpha(has ? 255 : 0);
                animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).translationY(has ? -Ui.dp(3) : 0)
                        .setDuration(has ? 240 : 160).setInterpolator(EASE).start();
            });
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                int i = strip.indexOfChild(this);
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        if (i > 0) strip.getChildAt(i - 1).requestFocus();
                        else back();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        if (i < strip.getChildCount() - 1) strip.getChildAt(i + 1).requestFocus();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_UP:
                        back();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        return true;
                }
                return false;
            });
        }
    }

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

        // Left: the glass panel with the groups.
        FrameLayout side = new FrameLayout(c);
        side.addView(new GlassView(c, 0, GlassView.DARK), new LayoutParams(-1, -1));
        View edge = new View(c);
        edge.setBackgroundColor(0x33FFFFFF);
        side.addView(edge, new LayoutParams(Math.max(1, Ui.dp(0.6f)), -1, Gravity.END));
        LinearLayout col = new NoOverlap(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(21), Ui.dp(32), Ui.dp(21), Ui.dp(20));
        TextView h = new TextView(c);
        h.setText("Customise");
        Ui.text(h, 18, 300, Ui.INK);
        h.setLetterSpacing(-0.01f);
        col.addView(h);
        TextView sub = new TextView(c);
        sub.setText("Changes show in the preview at once");
        Ui.text(sub, 9.6f, 400, 0x99FFFFFF);
        sub.setPadding(0, Ui.dp(3), 0, Ui.dp(12));
        col.addView(sub);
        list = new NoOverlap(c);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        View spacer = new View(c);
        col.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
        TextView keys = new TextView(c);
        keys.setText("OK to change  ·  Back to finish");
        Ui.text(keys, 9.6f, 400, 0x80FFFFFF);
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

        // Under the preview: what the strip shows, then the strip.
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
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.dp(74));
        slp.topMargin = Ui.dp(10);
        below.addView(strip, slp);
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

    /** Refresh every summary and the strip (after a change made anywhere). */
    void paint() {
        for (Row r : rows) { r.paint(); r.paintState(); }
        View f = findFocus();
        int keep = f != null && f.getParent() == strip ? strip.indexOfChild(f) : -1;
        if (level == 2 && openOption != null) {
            showChoices(openOption, keep);
        } else {
            showSettings(false);
            if (level == 1 && keep >= 0 && keep < strip.getChildCount()) strip.getChildAt(keep).requestFocus();
        }
    }

    // ---------------------------------------------------------------- level 1: a group's settings

    private void showSettings(boolean focus) {
        Context c = getContext();
        clearStrip();
        Prefs.Section s = active.section;
        if (s == null) {
            stripTitle.setText(ACTION_TV_SETTINGS);
            stripHint.setText("The TV's own picture, sound and network settings");
            return;
        }
        stripTitle.setText(title(s));
        stripHint.setText(focus ? "OK to see the choices" : "Right to change");
        int n = s.options.length + s.actions.length;
        for (final Prefs.Option o : s.options) {
            Card card = new Card(c);
            LinearLayout t = new NoOverlap(c);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.BOTTOM);
            t.setPadding(Ui.dp(11), Ui.dp(9), Ui.dp(11), Ui.dp(10));
            TextView label = new TextView(c);
            label.setText(o.label);
            Ui.text(label, 9.6f, 450, 0xB3FFFFFF);
            label.setSingleLine(true);
            TextView value = new TextView(c);
            String v = Prefs.label(c, o);
            if (o == Prefs.EYE && TvService.instance == null) v += " (helper off)";
            value.setText(v);
            Ui.text(value, 12, 550, Ui.INK);
            value.setMaxLines(2);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setPadding(0, Ui.dp(3), 0, 0);
            t.addView(label);
            t.addView(value);
            card.addView(t, new LayoutParams(-1, -1));
            card.ok = () -> showChoices(o, -1);
            addCard(card, n);
        }
        for (final String a : s.actions) {
            Card card = new Card(c);
            TextView t = new TextView(c);
            t.setText(a + "  ›");
            Ui.text(t, 11, 550, Ui.INK);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
            card.addView(t, new LayoutParams(-1, -1));
            card.ok = () -> listener.customiseAction(a);
            addCard(card, n);
        }
        if (focus) {
            level = 1;
            for (Row r : rows) r.paintState();
            if (strip.getChildCount() > 0) strip.getChildAt(0).requestFocus();
        }
    }

    // ---------------------------------------------------------------- level 2: one setting's choices

    private void showChoices(final Prefs.Option o, int focusIndex) {
        final Context c = getContext();
        openOption = o;
        level = 2;
        clearStrip();
        stripTitle.setText(title(active.section) + "  ›  " + o.label);
        stripHint.setText("OK to choose  ·  Back to go up");
        String cur = Prefs.get(c, o);
        int curIndex = 0;
        for (int i = 0; i < o.values.length; i++) {
            final String v = o.values[i];
            boolean on = v.equals(cur);
            if (on) curIndex = i;
            Card card = new Card(c);
            if (o == Prefs.WP_SET || o == Prefs.ART_SET) photoChoice(card, v, o.labels[i]);
            else if (o == Prefs.CLOCK) clockChoice(card, v, o.labels[i]);
            else textChoice(card, o.labels[i]);
            if (on) card.addView(tick(c), new LayoutParams(Ui.dp(16), Ui.dp(16), Gravity.TOP | Gravity.END));
            final int index = i;
            card.ok = () -> {
                Prefs.set(c, o, v);   // Home applies it at once, so the preview changes
                Sounds.pop();
                showChoices(o, index);
                for (Row r : rows) r.paint();
            };
            addCard(card, o.values.length);
        }
        for (Row r : rows) r.paintState();
        int f = focusIndex >= 0 ? focusIndex : curIndex;
        if (f < strip.getChildCount()) strip.getChildAt(f).requestFocus();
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
                    p.setTypeface(Ui.inter(getContext(), 200, true));
                    p.setTextSize(h * 0.42f);
                    cv.drawText("19:42", cx, cy + h * 0.15f, p);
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
        float gap = 11.5f;
        float w = Math.min(150, Math.max(70, (PREVIEW_W - gap * (n - 1)) / n));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(w), -1);
        if (strip.getChildCount() > 0) lp.leftMargin = Ui.dp(gap);
        strip.addView(card, lp);
    }

    private void clearStrip() {
        // Park focus on the panel's row while the cards go, without that row redoing the strip.
        rebuilding = true;
        if (strip.hasFocus() && active != null) active.requestFocus();
        strip.removeAllViews();
        rebuilding = false;
        for (Bitmap b : thumbs) b.recycle();
        thumbs.clear();
    }

    // ---------------------------------------------------------------- back and focus

    /** One level out. Returns false when already in the list (the page closes). */
    boolean back() {
        if (level == 2 && openOption != null) {
            Prefs.Section s = active.section;
            int idx = 0;
            for (int i = 0; i < s.options.length; i++) if (s.options[i] == openOption) idx = i;
            openOption = null;
            showSettings(true);
            if (idx < strip.getChildCount()) strip.getChildAt(idx).requestFocus();
            return true;
        }
        if (level == 1) {
            level = 0;
            active.requestFocus();
            stripHint.setText("Right to change");
            for (Row r : rows) r.paintState();
            return true;
        }
        return false;
    }

    @Override
    void show() {
        level = 0;
        openOption = null;
        active = rows.get(0);
        paint();
        super.show();
    }

    @Override
    void onHidden() {
        clearStrip();
    }

    @Override
    View firstFocus() {
        if (level > 0 && strip.getChildCount() > 0) return strip.getChildAt(0);
        return active != null ? active : rows.get(0);
    }

    static boolean isOk(int code) { return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER; }
}
