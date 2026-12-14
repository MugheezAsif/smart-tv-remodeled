package com.custom.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Handler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Installed apps, their artwork and colours, and the user's favourites. */
final class Apps {

    static final class App {
        String pkg, label, component;
        Intent launch;
        Bitmap banner;      // 16:9 TV artwork, or null
        Bitmap icon;        // square icon, used when there is no banner
        int color;          // accent colour for glow and shadows
        int edge;           // background colour around a logo banner
        Bitmap art;         // finished square tile artwork
        boolean flatBanner; // logo on a plain background: fit it; otherwise crop it
        long updated;
        boolean isInput;    // an HDMI port, the antenna, or AV
        String status;      // inputs: "Connected", a device name, ...
    }

    interface Listener { void onApps(List<App> apps); }

    static final String[] DEFAULT_FAVS = {
            "com.netflix.ninja", "com.google.android.youtube.tv", "com.amazon.amazonvideo.livingroom",
            "com.disney.disneyplus", "com.wbd.stream", "com.stremio.one", "com.spotify.tv.android",
            "org.videolan.vlc", "com.plexapp.android", "com.ionitech.airscreen"
    };

    static final List<String> HIDDEN = Arrays.asList(
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tungsten.setupwraith");

    private final Context ctx;
    private final Handler ui;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final Map<String, App> cache = new HashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private List<App> list = new ArrayList<>();
    private final Runnable loadNow = this::loadInBackground;

    Apps(Context c, Handler ui, Listener l) {
        ctx = c.getApplicationContext();
        this.ui = ui;
        listener = l;
        prefs = c.getSharedPreferences("home", Context.MODE_PRIVATE);
    }

    List<App> all() { return list; }

    App find(String pkg) {
        for (App a : list) if (a.pkg.equals(pkg)) return a;
        for (App a : inputs) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    List<App> inputs() { return inputs; }

    private List<App> inputs = new ArrayList<>();

    /** Bursts of package changes are grouped into one reload. */
    void load() {
        ui.removeCallbacks(loadNow);
        ui.postDelayed(loadNow, list.isEmpty() ? 0 : 600);
    }

    void shutdown() {
        ui.removeCallbacks(loadNow);
        worker.shutdownNow();
    }

    private void loadInBackground() {
        try {
            worker.execute(() -> {
                final List<App> fresh = query();
                final List<App> ins = Inputs.query(ctx);
                ui.post(() -> {
                    list = fresh;
                    inputs = ins;
                    listener.onApps(fresh);
                });
            });
        } catch (Exception ignored) {
            // shut down
        }
    }

    private List<App> query() {
        PackageManager pm = ctx.getPackageManager();
        Map<String, App> map = new LinkedHashMap<>();
        try {
            Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(tv, 0)) add(map, pm, ri, true);
            Intent phone = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(phone, 0)) add(map, pm, ri, false);
        } catch (Throwable ignored) {
            // keep whatever was found
        }
        synchronized (cache) { cache.keySet().retainAll(map.keySet()); }
        List<App> out = new ArrayList<>(map.values());
        App w = wallpapers();
        if (w != null) out.add(w);
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    /** The wallpaper gallery, listed as an app of its own (it opens inside Home). */
    static final String WALLPAPERS = "com.custom.home.wallpapers";
    private App wallpapers;

    private App wallpapers() {
        if (wallpapers != null) return wallpapers;
        try (java.io.InputStream in = ctx.getAssets().open("thumbs/v-aurora.jpg")) {
            Bitmap photo = android.graphics.BitmapFactory.decodeStream(in);
            if (photo == null) return null;
            int s = TileView.ART_PX;
            Bitmap art = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(art);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            // The picture fills the square (centre crop), slightly darkened so the sign stands out.
            int pw = photo.getWidth(), ph = photo.getHeight();
            c.drawBitmap(photo, new android.graphics.Rect((pw - ph) / 2, 0, (pw + ph) / 2, ph), new android.graphics.Rect(0, 0, s, s), p);
            c.drawColor(0x40000000);
            photo.recycle();
            // A white picture sign: a frame with mountains and a sun.
            float u = s / 256f;
            android.graphics.RectF frame = new android.graphics.RectF(70 * u, 82 * u, 186 * u, 174 * u);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(8 * u, 0, 2 * u, 0x66000000);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(9 * u);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            c.drawRoundRect(frame, 16 * u, 16 * u, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            c.save();
            c.clipRect(frame.left + 5 * u, frame.top + 5 * u, frame.right - 5 * u, frame.bottom - 5 * u);
            android.graphics.Path m = new android.graphics.Path();
            m.moveTo(frame.left, 166 * u);
            m.lineTo(108 * u, 122 * u);
            m.lineTo(134 * u, 148 * u);
            m.lineTo(152 * u, 132 * u);
            m.lineTo(frame.right, 166 * u);
            m.lineTo(frame.right, frame.bottom);
            m.lineTo(frame.left, frame.bottom);
            m.close();
            c.drawPath(m, p);
            c.restore();
            c.drawCircle(154 * u, 110 * u, 10 * u, p);
            App a = new App();
            a.pkg = WALLPAPERS;
            a.label = "Wallpapers";
            a.component = "gallery";
            a.art = art;
            a.color = 0xFF3FA796;   // the aurora's green, for the focus glow
            wallpapers = a;
            return a;
        } catch (Exception e) {
            return null;
        }
    }

    private void add(Map<String, App> map, PackageManager pm, ResolveInfo ri, boolean tv) {
        ActivityInfo ai = ri.activityInfo;
        String pkg = ai.packageName;
        if (pkg.equals(ctx.getPackageName()) || HIDDEN.contains(pkg) || map.containsKey(pkg)) return;
        try {
            long updated = pm.getPackageInfo(pkg, 0).lastUpdateTime;
            App old;
            synchronized (cache) { old = cache.get(pkg); }
            if (old != null && old.updated == updated && ai.name.equals(old.component)) {
                map.put(pkg, old);
                return;
            }
            App a = new App();
            a.pkg = pkg;
            a.updated = updated;
            a.component = ai.name;
            CharSequence label = ri.loadLabel(pm);
            a.label = label != null && label.length() > 0 ? label.toString().trim() : pkg;
            a.launch = new Intent(Intent.ACTION_MAIN)
                    .addCategory(tv ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(pkg, ai.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            Drawable banner = ai.loadBanner(pm);
            if (banner == null) banner = ai.applicationInfo.loadBanner(pm);
            if (banner != null) a.banner = toBitmap(banner, 320, 180);
            if (a.banner == null) a.icon = toBitmap(ri.loadIcon(pm), 192, 192);
            Bitmap src = a.banner != null ? a.banner : a.icon;
            if (src == null) return;
            a.color = Ui.vivid(Bitmap.createScaledBitmap(src, 1, 1, true).getPixel(0, 0));
            if (a.banner != null) inspectBanner(a);
            a.art = TileView.makeArt(a);
            a.banner = null;   // no longer needed once the artwork exists
            a.icon = null;
            synchronized (cache) { cache.put(pkg, a); }
            map.put(pkg, a);
        } catch (Throwable ignored) {
            // A broken app never takes the home screen down.
        }
    }

    /**
     * Logo banners have a plain background: we fit them and fill around them with that colour.
     * Samples sit 8% inside the edges, past any rounded corners or thin border the banner has.
     */
    private static void inspectBanner(App a) {
        Bitmap b = a.banner;
        int w = b.getWidth(), h = b.getHeight();
        int ix = Math.round(w * 0.08f), iy = Math.round(h * 0.08f);
        // Edge samples away from the corners, which are often rounded and transparent.
        float[] fx = {0.2f, 0.35f, 0.5f, 0.65f, 0.8f};
        float[] fy = {0.3f, 0.5f, 0.7f};
        int[] pts = new int[16];
        int n = 0;
        for (float f : fx) {
            pts[n++] = b.getPixel(Math.round(w * f), iy);
            pts[n++] = b.getPixel(Math.round(w * f), h - 1 - iy);
        }
        for (float f : fy) {
            pts[n++] = b.getPixel(ix, Math.round(h * f));
            pts[n++] = b.getPixel(w - 1 - ix, Math.round(h * f));
        }
        int best = 0, bestCount = 0;
        for (int p : pts) {
            if (Color.alpha(p) < 230) continue;
            int count = 0;
            for (int q : pts) if (close(p, q)) count++;
            if (count > bestCount) { bestCount = count; best = p; }
        }
        // A logo banner has smooth top and bottom edges (plain or gradient): extending them blends in.
        a.flatBanner = smoothRow(b, iy) && smoothRow(b, h - 1 - iy);
        a.edge = bestCount > 0 ? (best | 0xFF000000) : Ui.darken(a.color, 0.35f);
    }

    /** True when a row changes only gradually (ignoring transparent corner pixels). */
    private static boolean smoothRow(Bitmap b, int y) {
        int w = b.getWidth();
        int prev = 0, total = 0, steps = 40;
        boolean have = false;
        for (int i = 0; i <= steps; i++) {
            int p = b.getPixel(Math.round(w * (0.06f + 0.88f * i / steps)), y);
            if (Color.alpha(p) < 230) continue;
            if (have) {
                int d = Math.abs(Color.red(p) - Color.red(prev)) + Math.abs(Color.green(p) - Color.green(prev))
                        + Math.abs(Color.blue(p) - Color.blue(prev));
                if (d > 36) return false;
                total += d;
            }
            prev = p;
            have = true;
        }
        return have && total < 240;
    }

    private static boolean close(int p, int q) {
        return Math.abs(Color.red(p) - Color.red(q)) + Math.abs(Color.green(p) - Color.green(q))
                + Math.abs(Color.blue(p) - Color.blue(q)) < 45;
    }

    static Bitmap toBitmap(Drawable d, int w, int h) {
        if (d == null) return null;
        Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        copy.setBounds(0, 0, w, h);
        copy.draw(c);
        return b;
    }

    // ------------------------------------------------------------- favourites

    List<String> favourites() {
        Prefs.Profile prof = Prefs.current(ctx);
        if (prof.kids) {
            // Kids: the dock is exactly the apps a parent allowed, in name order.
            List<String> out = new ArrayList<>();
            for (App a : list) if (prof.allowed.contains(a.pkg)) out.add(a.pkg);
            return out;
        }
        String saved = prefs.getString(Prefs.scoped(ctx, "favs"), null);
        List<String> out = new ArrayList<>();
        if (saved == null) {
            for (String p : DEFAULT_FAVS) if (find(p) != null) out.add(p);
            if (!list.isEmpty()) save(out);
        } else if (!saved.isEmpty()) {
            for (String p : saved.split(",")) if (!p.isEmpty() && !out.contains(p)) out.add(p);
        }
        return out;
    }

    boolean isFav(String pkg) { return favourites().contains(pkg); }

    /** Returns true if added, false if removed. */
    boolean toggleFav(String pkg) {
        List<String> f = favourites();
        boolean added = !f.remove(pkg);
        if (added) f.add(pkg);
        save(f);
        return added;
    }

    /** Move a favourite one place left (-1) or right (+1). */
    void moveFav(String pkg, int delta) {
        List<String> f = favourites();
        int i = f.indexOf(pkg), j = i + delta;
        if (i < 0 || j < 0 || j >= f.size()) return;
        Collections.swap(f, i, j);
        save(f);
    }

    /**
     * Apps used most recently, newest first (needs usage access, granted over ADB).
     * Returns an empty list if the permission is missing.
     */
    List<App> recents(int max) {
        List<App> out = new ArrayList<>();
        try {
            android.app.usage.UsageStatsManager um =
                    (android.app.usage.UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            List<android.app.usage.UsageStats> st = um.queryUsageStats(
                    android.app.usage.UsageStatsManager.INTERVAL_BEST, now - 14L * 86_400_000L, now);
            if (st == null) return out;
            Map<String, Long> last = new HashMap<>();
            for (android.app.usage.UsageStats u : st) {
                if (u.getTotalTimeInForeground() < 3000) continue;
                Long prev = last.get(u.getPackageName());
                if (prev == null || u.getLastTimeUsed() > prev) last.put(u.getPackageName(), u.getLastTimeUsed());
            }
            List<Map.Entry<String, Long>> es = new ArrayList<>(last.entrySet());
            Collections.sort(es, (a, b) -> Long.compare(b.getValue(), a.getValue()));
            for (Map.Entry<String, Long> e : es) {
                App a = null;
                for (App x : list) if (x.pkg.equals(e.getKey())) a = x;
                if (a != null) out.add(a);
                if (out.size() >= max) break;
            }
        } catch (Throwable ignored) {
            // no permission or no data: no recents row
        }
        return out;
    }

    private void save(List<String> f) {
        StringBuilder sb = new StringBuilder();
        for (String p : f) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        // Written straight to disk: the TV is often switched off at the wall, which loses a
        // write that is still waiting in the background (the dock lost two apps that way).
        prefs.edit().putString(Prefs.scoped(ctx, "favs"), sb.toString()).commit();
    }
}
