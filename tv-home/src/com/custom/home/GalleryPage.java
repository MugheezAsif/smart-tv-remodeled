package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The wallpaper gallery: every live wallpaper and photo in rows by kind, with the one in focus
 * filling the screen behind. OK makes it the wallpaper.
 */
final class GalleryPage extends Page {

    /** One wallpaper: a video clip or a photo. */
    private static final class Item {
        final VideoWall.Clip clip;
        final Photos.Photo photo;
        final String id, title;
        Item(VideoWall.Clip clip) { this.clip = clip; photo = null; id = clip.id; title = clip.title; }
        Item(Photos.Photo p, String title) { clip = null; photo = p; id = p.id; this.title = title; }
        boolean live() { return clip != null; }
    }

    /** Rows of live wallpapers, by what they show. */
    static final String[][] LIVE_ROWS = {
            {"snow", "Mountains and snow"}, {"water", "Ocean and lakes"}, {"desert", "Deserts and canyons"},
            {"forest", "Forests and fields"}, {"sky", "Sky and stars"}, {"city", "City and lights"}, {"abstract", "Abstract"}};
    static final String[][] PHOTO_ROWS = {
            {"dawn", "Dawn"}, {"day", "Day"}, {"dusk", "Dusk"}, {"night", "Night"}, {"abstract", "Abstract 3D"}, {"mine", "Your photos"}};

    private static final float CARD_W = 184, CARD_H = 103.5f, CARD_R = 10;

    private final Photos photos;
    private final java.util.function.Consumer<String> say;
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gallery-thumbs");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    /** The big picture has its own thread, so it never waits behind the thumbnails. */
    private final ExecutorService heroLoader = Executors.newSingleThreadExecutor(r -> new Thread(r, "gallery-hero"));
    private final List<Card> cards = new ArrayList<>();
    private int generation;

    // The picture behind everything: the wallpaper in focus, crossfaded.
    private final ImageView[] hero = new ImageView[2];
    private final Bitmap[] heroBitmap = new Bitmap[2];
    private int heroFront;
    private String heroId;

    private final TextView name, meta, hint;
    private final FrameLayout heroLayer;
    private final Glide.Vertical rowsScroll;
    private final LinearLayout rows;
    private Card focused;

    GalleryPage(Context c, Host host, java.util.function.Consumer<String> say) {
        super(c, host, "Wallpapers");
        this.say = say;
        photos = new Photos(c);

        // Speed: this page draws its own dark backdrop and pictures, so the frosted glass every
        // other page uses (a costly full-screen pass, hidden under the picture anyway) is off.
        glassBg.setVisibility(GONE);
        heroLayer = new FrameLayout(c);
        heroLayer.setBackgroundColor(0xFF0B0D12);
        FrameLayout pictures = new FrameLayout(c);   // the two pictures swap order here, under the shading
        heroLayer.addView(pictures, new LayoutParams(-1, -1));
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(c);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            // Dimmed as it is drawn (free), instead of another full-screen shading layer.
            v.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFFA6A6A6, android.graphics.PorterDuff.Mode.MULTIPLY));
            pictures.addView(v, new LayoutParams(-1, -1));
            hero[i] = v;
        }
        // Dark at the bottom (the rows) and the left (the text), clear at the top right.
        View bottom = new View(c);
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0xB3000000, 0xE6000000}));
        heroLayer.addView(bottom, new LayoutParams(-1, Ui.dp(330), Gravity.BOTTOM));
        // Shade behind the title: a radial fade from the top-left corner, so it has no edge
        // anywhere, flattened into an oval to cover only the text's area.
        View left = new View(c);
        GradientDrawable shade = new GradientDrawable();
        shade.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        shade.setColors(new int[]{0x99000000, 0x4D000000, 0x00000000});
        shade.setGradientCenter(0f, 0f);
        shade.setGradientRadius(Ui.dp(600));
        left.setBackground(shade);
        left.setPivotX(0);
        left.setPivotY(0);
        left.setScaleY(0.5f);
        heroLayer.addView(left, new LayoutParams(Ui.dp(600), Ui.dp(600), Gravity.TOP));
        addView(heroLayer, 1, new LayoutParams(-1, -1));   // over the glass, under the content

        count.setText("");
        LinearLayout info = new NoOverlap(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(Ui.dp(2), Ui.dp(8), 0, 0);
        name = new TextView(c);
        Ui.text(name, 22, 400, Ui.INK);
        name.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x99000000);
        name.setSingleLine(true);
        meta = new TextView(c);
        Ui.text(meta, 11, 450, Ui.INK_SOFT);
        meta.setShadowLayer(Ui.dp(4), 0, Ui.dp(1), 0x99000000);
        meta.setPadding(0, Ui.dp(4), 0, 0);
        hint = new TextView(c);
        Ui.text(hint, 10, 500, Ui.INK_MUTE);
        hint.setShadowLayer(Ui.dp(4), 0, Ui.dp(1), 0x99000000);
        hint.setPadding(0, Ui.dp(6), 0, 0);
        info.addView(name);
        info.addView(meta);
        info.addView(hint);
        content.addView(info);

        View space = new View(c);
        content.addView(space, new LinearLayout.LayoutParams(-1, 0, 1f));

        rowsScroll = new Glide.Vertical(c);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        rowsScroll.setClipChildren(false);
        rowsScroll.setClipToPadding(false);
        rows = new NoOverlap(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        rows.setPadding(0, Ui.dp(6), 0, Ui.dp(26));
        rowsScroll.addView(rows, new LayoutParams(-1, -2));
        content.addView(rowsScroll, new LinearLayout.LayoutParams(-1, Ui.dp(282)));
        // Rows may draw past their sides and bottom (the focused card grows a little), but never
        // up over the title: a plain clip, much cheaper than the fading edge that used to hide it.
        rowsScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                v.setClipBounds(new android.graphics.Rect(-Ui.dp(80), -Ui.dp(12), r - l + Ui.dp(80), b - t + Ui.dp(60))));
        content.setClipChildren(false);
    }

    // ---------------------------------------------------------------- building

    @Override
    void build() {
        Context c = getContext();
        rows.removeAllViews();
        cards.clear();
        int live = 0, stills = 0;
        List<VideoWall.Clip> clips = VideoWall.clips(c);
        for (String[] r : LIVE_ROWS) {
            List<Item> items = new ArrayList<>();
            for (VideoWall.Clip k : clips) if (r[0].equals(k.tag)) items.add(new Item(k));
            items.sort((x, y) -> Boolean.compare(y.clip.fps >= 50, x.clip.fps >= 50));   // smoothest first
            live += items.size();
            addRow("Live  ·  " + r[1], items);
        }
        photos.setSet(c, "all");
        for (String[] r : PHOTO_ROWS) {
            List<Item> items = new ArrayList<>();
            if (r[0].equals("mine")) {
                for (java.io.File f : PhoneServer.MyPhotos.list(c))
                    items.add(new Item(new Photos.Photo("my:" + f.getName(), "mine", "", f), "Your photo"));
            } else {
                int n = 0;
                for (Photos.Photo p : photos.all())
                    if (p.mood.equals(r[0])) items.add(new Item(p, r[0].equals("abstract") ? "Abstract " + (++n) : moodTitle(p)));
            }
            stills += items.size();
            addRow((r[0].equals("abstract") || r[0].equals("mine") ? "" : "Photos  ·  ") + r[1], items);
        }
        count.setText(live + " live  ·  " + stills + " photos");
        marks();
    }

    private static String moodTitle(Photos.Photo p) {
        return p.author == null || p.author.isEmpty() ? "Photo" : "By " + p.author;
    }

    private void addRow(String label, List<Item> items) {
        if (items.isEmpty()) return;
        Context c = getContext();
        LinearLayout row = new NoOverlap(c);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        TextView t = new TextView(c);
        t.setText(label + "   " + items.size());
        Ui.text(t, 11.5f, 550, Ui.INK_SOFT);
        t.setShadowLayer(Ui.dp(4), 0, Ui.dp(1), 0x99000000);
        t.setPadding(Ui.dp(2), Ui.dp(8), 0, Ui.dp(8));
        row.addView(t);
        Glide.Horizontal strip = new Glide.Horizontal(c);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setOverScrollMode(OVER_SCROLL_NEVER);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);
        LinearLayout line = new NoOverlap(c);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.setPadding(Ui.dp(2), Ui.dp(6), Ui.dp(60), Ui.dp(8));
        for (int i = 0; i < items.size(); i++) {
            Card card = new Card(c, items.get(i), i == 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(CARD_W), Ui.dp(CARD_H));
            if (i > 0) lp.leftMargin = Ui.dp(12);
            line.addView(card, lp);
            cards.add(card);
        }
        strip.addView(line, new LayoutParams(-2, -2));
        row.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---------------------------------------------------------------- one card

    private final class Card extends FrameLayout {
        final Item item;
        final ImageView img;
        final Widget.FocusGlow ring = new Widget.FocusGlow(Ui.dp(CARD_R));
        View tick;
        Bitmap thumb;

        Card(Context c, Item item, boolean first) {
            super(c);
            this.item = item;
            setFocusable(true);
            setClipChildren(false);
            GradientDrawable fill = new GradientDrawable();
            fill.setCornerRadius(Ui.dp(CARD_R));
            fill.setColor(0x26FFFFFF);
            setBackground(fill);
            img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setClipToOutline(true);
            img.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(CARD_R));
                }
            });
            addView(img, new LayoutParams(-1, -1));
            View shade = new View(c);
            GradientDrawable sh = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xA6000000, 0});
            float r = Ui.dp(CARD_R);
            sh.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
            shade.setBackground(sh);
            addView(shade, new LayoutParams(-1, Ui.dp(36), Gravity.BOTTOM));
            TextView t = new TextView(c);
            t.setText(item.title);
            Ui.text(t, 10, 550, Ui.INK);
            t.setShadowLayer(Ui.dp(3), 0, Ui.dp(1), 0xCC000000);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LayoutParams tlp = new LayoutParams(-1, -2, Gravity.BOTTOM);
            tlp.leftMargin = Ui.dp(8);
            tlp.rightMargin = Ui.dp(8);
            tlp.bottomMargin = Ui.dp(6);
            addView(t, tlp);
            if (item.live()) addView(badge(c, item.clip.fps >= 50 ? "LIVE  ·  60" : "LIVE"), badgeLp());
            setForeground(ring);
            setOnFocusChangeListener((v, has) -> {
                ring.setAlpha(has ? 255 : 0);
                animate().scaleX(has ? 1.07f : 1f).scaleY(has ? 1.07f : 1f).setDuration(has ? 220 : 160).setInterpolator(EASE).start();
                if (has) onCardFocused(this);
            });
            setOnClickListener(v -> choose(this));
            if (first) setOnKeyListener((v, code, e) -> {
                if (e.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_LEFT) { host.onPageExitLeft(); return true; }
                return false;
            });
        }

        void setInUse(boolean on) {
            if (on && tick == null) {
                tick = tickView(getContext());
                addView(tick, new LayoutParams(Ui.dp(17), Ui.dp(17), Gravity.TOP | Gravity.END));
            } else if (!on && tick != null) {
                removeView(tick);
                tick = null;
            }
        }
    }

    private static LayoutParams badgeLp() {
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.leftMargin = Ui.dp(7);
        lp.topMargin = Ui.dp(7);
        return lp;
    }

    private static TextView badge(Context c, String text) {
        TextView b = new TextView(c);
        b.setText(text);
        Ui.text(b, 7.7f, 700, Ui.INK);
        b.setLetterSpacing(0.04f);
        b.setPadding(Ui.dp(6), Ui.dp(2), Ui.dp(6), Ui.dp(2));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(99));
        g.setColor(0x8C000000);
        b.setBackground(g);
        return b;
    }

    private static View tickView(Context c) {
        View v = new Widget.Draw(c, (cv, w, h, p) -> {
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            cv.drawCircle(w / 2f, h / 2f, w / 2f, p);
            p.setColor(0xFF111111);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(w * 0.12f);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(w * 0.28f, h * 0.52f);
            path.lineTo(w * 0.44f, h * 0.67f);
            path.lineTo(w * 0.72f, h * 0.36f);
            cv.drawPath(path, p);
        });
        v.setTranslationX(Ui.dp(5));
        v.setTranslationY(-Ui.dp(5));
        return v;
    }

    // ---------------------------------------------------------------- focus, choosing

    private final Runnable showHero = () -> { if (focused != null) loadHero(focused.item); };

    private void onCardFocused(Card card) {
        focused = card;
        Item it = card.item;
        Context c = getContext();
        name.setText(it.title);
        if (it.live()) {
            String row = it.clip.tag;
            for (String[] r : LIVE_ROWS) if (r[0].equals(it.clip.tag)) row = r[1];
            boolean here = VideoWall.have(c, it.clip);
            meta.setText("Live wallpaper  ·  " + (VideoWall.uhd(c) ? "4K" : "HD") + "  ·  " + it.clip.fps + " fps  ·  " + row
                    + (here ? "" : "  ·  getting it ready"));
        } else if (it.photo.file != null) {
            meta.setText("Your photo  ·  sent from a phone");
        } else {
            meta.setText((it.photo.mood.equals("abstract") ? "Rendered 3D art" : "Photo by " + it.photo.author) + "  ·  3840 × 2160");
        }
        hint.setText(inUse(it) ? "In use" : "OK to use as your wallpaper");
        removeCallbacks(showHero);
        postDelayed(showHero, heroId == null ? 0 : 220);
    }

    private boolean inUse(Item it) {
        Context c = getContext();
        String v = Prefs.get(c, Prefs.WP_VIDEO);
        if (it.live()) return v.equals(it.id);
        return v.equals("off") && it.id.equals(Prefs.pinnedPhoto(c));
    }

    private void choose(Card card) {
        Context c = getContext();
        Item it = card.item;
        if (it.live()) {
            Prefs.set(c, Prefs.WP_VIDEO, it.id);
        } else {
            Prefs.pinPhoto(c, it.id);
            Prefs.set(c, Prefs.WP_VIDEO, "off");
        }
        Sounds.pop();
        marks();
        hint.setText("In use");
        if (say != null) say.accept("“" + it.title + "” is your wallpaper");
    }

    private void marks() {
        for (Card k : cards) k.setInUse(inUse(k.item));
    }

    // ---------------------------------------------------------------- pictures

    private void loadHero(final Item it) {
        if (it.id.equals(heroId)) return;
        heroId = it.id;
        final Context app = getContext().getApplicationContext();
        final int gen = generation;
        heroLoader.execute(() -> {
            if (gen != generation || !it.id.equals(heroId)) return;
            Bitmap b = it.live() ? posterHw(app, it.clip, 1)
                    : it.photo.file != null ? Photos.decodeFile(it.photo.file, false)
                    : Photos.decode(app, it.photo.id, 2, Bitmap.Config.HARDWARE);
            final Bitmap bm = b;
            post(() -> {
                if (bm == null) return;
                if (!open || gen != generation || !it.id.equals(heroId)) { bm.recycle(); return; }
                int back = 1 - heroFront;
                ImageView v = hero[back];
                v.animate().cancel();
                if (heroBitmap[back] != null) heroBitmap[back].recycle();
                heroBitmap[back] = bm;
                v.setImageBitmap(bm);
                v.setAlpha(0f);
                v.bringToFront();
                ((View) v.getParent()).invalidate();
                final int old = heroFront;
                heroFront = back;
                v.animate().alpha(1f).setDuration(380).setInterpolator(EASE).withEndAction(() -> {
                    if (heroFront != back) return;
                    hero[old].setAlpha(0f);
                    // Speed: the picture now covers the screen, so the dark backdrop under it
                    // would only be painted for nothing on every frame.
                    heroLayer.setBackground(null);
                }).start();
            });
        });
    }

    /** A clip's still, decoded straight into graphics memory. */
    private static Bitmap posterHw(Context c, VideoWall.Clip k, int sample) {
        try (java.io.InputStream in = c.getAssets().open("videos/" + k.id + ".jpg")) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.HARDWARE;
            return android.graphics.BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) {
            return null;
        }
    }

    /** Thumbnails load row by row, the visible rows first; they are let go when the page closes. */
    private void loadThumbs() {
        final Context app = getContext().getApplicationContext();
        final int gen = generation;
        for (final Card k : new ArrayList<>(cards)) {
            if (k.thumb != null) continue;
            loader.execute(() -> {
                if (gen != generation) return;
                Item it = k.item;
                // Small copies made ahead of time (assets/thumbs): a few milliseconds each,
                // instead of decoding the full 4K picture for every card.
                Bitmap b = it.photo != null && it.photo.file != null ? hwCopy(Photos.decodeFile(it.photo.file, true))
                        : thumb(app, (it.live() ? "v-" : "p-") + it.id);
                if (b == null) b = it.live() ? posterHw(app, it.clip, 4) : Photos.decode(app, it.photo.id, 8, Bitmap.Config.HARDWARE);
                if (b == null) return;
                final Bitmap bm = b;
                post(() -> {
                    if (gen != generation || !open) { bm.recycle(); return; }
                    k.thumb = bm;
                    k.img.setImageBitmap(bm);   // no fade per card: dozens at once would cost frames
                });
            });
        }
    }

    private static Bitmap thumb(Context c, String name) {
        try (java.io.InputStream in = c.getAssets().open("thumbs/" + name + ".jpg")) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.HARDWARE;
            return android.graphics.BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap hwCopy(Bitmap b) {
        if (b == null) return null;
        Bitmap h = b.copy(Bitmap.Config.HARDWARE, false);
        if (h == null) return b;
        b.recycle();
        return h;
    }

    // ---------------------------------------------------------------- page

    @Override
    void show() {
        generation++;
        build();   // cheap, and picks up photos sent from a phone since last time
        heroId = null;
        super.show();
        heroLayer.setAlpha(0f);
        heroLayer.animate().alpha(1f).setStartDelay(0).setDuration(260).setInterpolator(EASE).start();
        loadThumbs();
    }

    @Override
    void hide() {
        if (open) heroLayer.animate().alpha(0f).setStartDelay(90).setDuration(230).setInterpolator(EASE).start();
        super.hide();
    }

    @Override
    void onHidden() {
        generation++;
        removeCallbacks(showHero);
        for (Card k : cards) {
            k.img.setImageDrawable(null);
            if (k.thumb != null) k.thumb.recycle();
            k.thumb = null;
        }
        heroLayer.setBackgroundColor(0xFF0B0D12);
        for (int i = 0; i < 2; i++) {
            hero[i].setImageDrawable(null);
            hero[i].setAlpha(0f);
            if (heroBitmap[i] != null) heroBitmap[i].recycle();
            heroBitmap[i] = null;
        }
        heroId = null;
    }

    @Override
    View firstFocus() {
        for (Card k : cards) if (inUse(k.item)) return k;
        return cards.isEmpty() ? null : cards.get(0);
    }
}
