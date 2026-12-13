package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The bundled 4K photo collection, chosen to match the time of day. */
final class Photos {

    static final class Photo {
        final String id, mood, author;
        final java.io.File file;   // a photo sent from a phone, or null for a bundled one
        Photo(String id, String mood, String author) { this(id, mood, author, null); }
        Photo(String id, String mood, String author, java.io.File file) {
            this.id = id;
            this.mood = mood;
            this.author = author;
            this.file = file;
        }
    }

    private final List<Photo> all = new ArrayList<>();
    private final List<Photo> deck = new ArrayList<>();
    private final Random rnd = new Random();
    private String deckMood;

    Photos(Context c) {
        try (InputStream in = c.getAssets().open("wallpapers/wallpapers.json")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            JSONArray arr = new JSONArray(bo.toString("UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                all.add(new Photo(o.getString("id"), o.optString("mood", "day"), o.optString("author", "")));
            }
        } catch (Exception ignored) {
            // No photos: the wallpaper simply stays dark.
        }
    }

    boolean isEmpty() { return all.isEmpty(); }

    static String moodNow() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h >= 5 && h < 9) return "dawn";
        if (h >= 9 && h < 16) return "day";
        if (h >= 16 && h < 20) return "dusk";
        return "night";
    }

    /** Which photos to show: "auto" (time of day), a mood, "all", or "mine" (sent from a phone). */
    String set = "auto";
    private Context ctx;

    void setSet(Context c, String s) {
        ctx = c.getApplicationContext();
        if (!s.equals(set)) deck.clear();
        set = s;
    }

    /** One photo of a set ("auto", a mood or "all"), for a thumbnail. */
    Photo sample(String s) {
        String mood = s.equals("auto") ? moodNow() : s;
        for (Photo p : all) if (s.equals("all") || p.mood.equals(mood)) return p;
        return all.isEmpty() ? null : all.get(0);
    }

    /** Next photo for this time of day, never the same one twice in a row. */
    /** A photo chosen in the gallery: shown on its own, without changing (null: none). */
    String pinned;

    /** Every photo that ships with the app, in order. */
    List<Photo> all() { return all; }

    Photo find(String id) {
        if (id == null) return null;
        if (id.startsWith("my:") && ctx != null) {
            for (java.io.File f : PhoneServer.MyPhotos.list(ctx)) if (("my:" + f.getName()).equals(id)) return new Photo(id, "mine", "", f);
            return null;
        }
        for (Photo p : all) if (p.id.equals(id)) return p;
        return null;
    }

    Photo next(String avoidId) {
        if (all.isEmpty()) return null;
        Photo pin = find(pinned);
        if (pin != null) return pin;
        String mood = set.equals("auto") ? moodNow() : set;
        if (set.equals("mine") && ctx != null && deck.isEmpty()) deckMood = null;   // pick up new photos
        if (!mood.equals(deckMood) || deck.isEmpty()) {
            deck.clear();
            if (set.equals("mine") && ctx != null) {
                for (java.io.File f : PhoneServer.MyPhotos.list(ctx)) deck.add(new Photo("my:" + f.getName(), "mine", "", f));
            } else if (set.equals("all")) {
                deck.addAll(all);
            } else {
                for (Photo p : all) if (p.mood.equals(mood)) deck.add(p);
            }
            if (deck.isEmpty()) for (Photo p : all) if (p.mood.equals(moodNow())) deck.add(p);   // no photos of your own yet
            if (deck.isEmpty()) deck.addAll(all);
            Collections.shuffle(deck, rnd);
            deckMood = mood;
        }
        Photo p = deck.remove(0);
        if (p.id.equals(avoidId) && !deck.isEmpty()) {
            deck.add(p);
            p = deck.remove(0);
        }
        return p;
    }

    /**
     * Decodes a 3840 x 2160 photo straight down to 1920 x 1080 (the TV's interface resolution).
     * Full 8-bit colour, so skies have no banding.
     */
    static Bitmap decode(Context c, String id) {
        return decode(c, id, 2, Bitmap.Config.HARDWARE);
    }

    /**
     * sample 2 gives the full-screen picture, held in GPU memory only (no second copy in RAM).
     * sample 16 gives a 240 x 135 copy for the frosted glass.
     */
    /** A phone photo: scaled to cover the 1920 x 1080 screen (or 240 x 135 for the glass). */
    static Bitmap decodeFile(java.io.File f, boolean small) {
        try {
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), b);
            if (b.outWidth <= 0) return null;
            int tw = small ? 240 : 1920, th = small ? 135 : 1080;
            int sample = 1;
            while (b.outWidth / (sample * 2) >= tw && b.outHeight / (sample * 2) >= th) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inMutable = true;
            Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
            if (src == null) return null;
            // Centre-crop to 16:9 at the target size.
            float s = Math.max(tw / (float) src.getWidth(), th / (float) src.getHeight());
            Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(out);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(s, s);
            m.postTranslate((tw - src.getWidth() * s) / 2f, (th - src.getHeight() * s) / 2f);
            cv.drawBitmap(src, m, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            src.recycle();
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    static Bitmap decode(Context c, String id, int sample, Bitmap.Config config) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = config;
        o.inScaled = false;
        o.inMutable = config != Bitmap.Config.HARDWARE;
        try (InputStream in = c.getAssets().open("wallpapers/" + id + ".jpg")) {
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable e) {
            return null;
        }
    }
}
