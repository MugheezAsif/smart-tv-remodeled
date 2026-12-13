package com.custom.home;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Customisation settings and profiles. Look-and-feel settings that belong to a person (wallpaper,
 * clock, dock, widgets, favourites) are kept per profile; TV-wide ones (glass, eye comfort,
 * sounds, motion) are shared. Unknown or damaged values fall back to the default.
 */
final class Prefs {
    private Prefs() {}

    // ---------------------------------------------------------------- options

    static final class Option {
        final String key, label;
        String[] values, labels;   // fixed, except the video list, which comes from videos.json
        final boolean perProfile;
        /** The default when it isn't the first choice (for choices shown in their natural order). */
        String fallback;
        Option(String key, String label, boolean perProfile, String[] values, String[] labels) {
            this.key = key;
            this.label = label;
            this.perProfile = perProfile;
            this.values = values;
            this.labels = labels;
        }
        Option orDefault(String v) { fallback = v; return this; }
        String def() { return fallback != null ? fallback : values[0]; }
    }

    static final class Section {
        final String title;
        final Option[] options;
        final String[] actions;   // rows that open something instead of changing a value
        Section(String title, Option[] options, String... actions) {
            this.title = title;
            this.options = options;
            this.actions = actions;
        }
    }

    static final String ACTION_WIDGETS = "Choose widgets", ACTION_PROFILES = "Profiles and kids mode",
            ACTION_PHONE = "Send photos from a phone", ACTION_GALLERY = "Wallpaper gallery";

    static final Option WP_SET = new Option("wp_set", "Photos", true,
            new String[]{"auto", "dawn", "day", "dusk", "night", "abstract", "mine", "all"},
            new String[]{"Follow time of day", "Dawn", "Day", "Dusk", "Night", "Abstract 3D", "Your photos", "All photos"});
    /** Video wallpapers (ids from assets/videos.json): downloaded once, then played in 4K. */
    static final Option WP_VIDEO = new Option("wp_video", "Video", true,
            new String[]{"off", "aurora", "stars", "alps", "lake", "forest", "peaks", "wheat", "dusk", "storm", "waves", "turtle", "ribbon"},
            new String[]{"Off (photos)", "Aurora", "Starry sky", "Alps at night", "Sunrise lake", "Forest sunrise", "Mountain sunset",
                    "Golden field", "Beach at dusk", "Storm clouds", "Ocean from above", "Sea turtle", "Abstract ribbon"});
    static final Option WP_VIDEO_Q = new Option("wp_video_q", "Video quality", true,
            new String[]{"4k", "smooth"}, new String[]{"4K", "HD"});
    static final Option WP_EVERY = new Option("wp_every", "Change every", true,
            new String[]{"120", "60", "300", "900", "86400"},
            new String[]{"2 minutes", "1 minute", "5 minutes", "15 minutes", "Once a day"});
    static final Option WP_MOTION = new Option("wp_motion", "Motion", true,
            new String[]{"zoom", "still"}, new String[]{"Gentle zoom", "Still"});
    static final Option CLOCK = new Option("clock_style", "Style", true,
            new String[]{"large", "stacked", "bold", "minimal", "seconds", "outline", "analogue", "words", "off"},
            new String[]{"Large", "Stacked", "Bold", "Minimal", "With seconds", "Outline", "Analogue", "In words", "Hidden"});
    static final Option CLOCK_SIZE = new Option("clock_size", "Size", true,
            new String[]{"normal", "small", "large"}, new String[]{"Normal", "Small", "Large"});
    static final Option CLOCK_COLOUR = new Option("clock_colour", "Colour", true,
            new String[]{"white", "warm", "ice", "mint", "rose"}, new String[]{"White", "Warm", "Ice", "Mint", "Rose"});
    static final Option CLOCK_24 = new Option("clock_24", "Time format", true,
            new String[]{"auto", "24", "12"}, new String[]{"Like the TV", "24-hour", "12-hour"});
    static final Option DATE = new Option("date", "Date", true,
            new String[]{"on", "short", "numeric", "off"}, new String[]{"Saturday 12 December", "Sat 12 Dec", "12/12", "Hidden"});
    static final Option GREETING = new Option("greeting", "Greeting", true, new String[]{"on", "off"}, new String[]{"Shown", "Hidden"});
    static final Option DOCK_SIZE = new Option("dock_size", "Size", true,
            new String[]{"large", "compact"}, new String[]{"Large", "Compact"});
    static final Option DOCK_NAMES = new Option("dock_names", "Names under tiles", true,
            new String[]{"off", "on"}, new String[]{"Hidden", "Shown"});
    static final Option FOCUS_TEXT = new Option("focus_text", "App name above the dock", true,
            new String[]{"full", "name", "off"}, new String[]{"Name and hint", "Name only", "Hidden"});
    static final Option FAV_LABEL = new Option("fav_label", "\u201CFavourites\u201D label", true,
            new String[]{"on", "off"}, new String[]{"Shown", "Hidden"});
    static final Option WIDGET_SIZE = new Option("widget_size", "Size", true,
            new String[]{"small", "medium", "large"}, new String[]{"Small", "Medium", "Large"}).orDefault("medium");
    static final Option WIDGETS_ON = new Option("widgets_on", "Widgets", true,
            new String[]{"on", "off"}, new String[]{"Shown", "Hidden"});
    static final Option GLASS = new Option("glass", "Glass", false,
            new String[]{"frosted", "liquid", "clear", "solid", "solid3d"}, new String[]{"Frosted", "Liquid glass", "Clear", "Solid (fastest)", "Abstract 3D"});
    static final Option GLOW = new Option("glow", "Ambient glow", false, new String[]{"on", "off"}, new String[]{"On", "Off"});
    static final Option TEXT = new Option("text", "Text size", false,
            new String[]{"normal", "large"}, new String[]{"Normal", "Large"});
    static final Option EYE = new Option("eye", "Eye comfort", false,
            new String[]{"off", "sunset", "always"}, new String[]{"Off", "After sunset", "Always"});
    static final Option EYE_WARMTH = new Option("eye_warmth", "Warmth", false,
            new String[]{"medium", "low", "high"}, new String[]{"Medium", "Low", "High"});
    static final Option SOUNDS = new Option("sounds", "Interface sounds", false,
            new String[]{"off", "soft", "tap", "bubble"}, new String[]{"Off", "Soft", "Tap", "Bubble"});
    static final Option MOTION = new Option("motion", "Motion", false,
            new String[]{"full", "reduced"}, new String[]{"Full", "Reduced"});

    static final Option ART_SET = new Option("art_set", "Photos", true,
            new String[]{"all", "auto", "mine"}, new String[]{"All photos", "Follow time of day", "Your photos"});
    static final Option ART_EVERY = new Option("art_every", "Change every", true,
            new String[]{"300", "120", "900", "3600"}, new String[]{"5 minutes", "2 minutes", "15 minutes", "1 hour"});
    static final Option ART_WIDGETS = new Option("art_widgets", "Widgets", true,
            new String[]{"weather,sky", "weather", "sky", "none"}, new String[]{"Weather and sky", "Weather", "Sky tonight", "None"});
    static final Option ART_SAVER = new Option("art_saver", "Screensaver", false,
            new String[]{"on", "off"}, new String[]{"Art mode", "TV's own"});
    static final Option ART_NIGHT = new Option("art_night", "Late at night", true,
            new String[]{"normal", "warm"}, new String[]{"Normal", "Warm and dim"});

    static final Section[] SECTIONS = {
            new Section("Wallpaper", new Option[]{WP_SET, WP_VIDEO_Q, WP_EVERY, WP_MOTION}, ACTION_GALLERY, ACTION_PHONE),
            new Section("Clock", new Option[]{CLOCK, CLOCK_SIZE, CLOCK_COLOUR, CLOCK_24, DATE, GREETING}),
            new Section("Dock", new Option[]{DOCK_SIZE, DOCK_NAMES, FOCUS_TEXT, FAV_LABEL}),
            new Section("Widgets", new Option[]{WIDGETS_ON, WIDGET_SIZE}, ACTION_WIDGETS),
            new Section("Look and sound", new Option[]{GLASS, GLOW, TEXT, SOUNDS, MOTION}),
            new Section("Night", new Option[]{EYE, EYE_WARMTH}),
            new Section("Art mode", new Option[]{ART_SET, ART_EVERY, ART_WIDGETS, ART_NIGHT, ART_SAVER}),
            new Section("People", new Option[0], ACTION_PROFILES),
    };

    static SharedPreferences sp(Context c) { return Store.prefs(c); }

    /** The video wallpaper choices come from assets/videos.json; Home calls this first thing. */
    static synchronized void loadVideoChoices(Context c) {
        java.util.List<VideoWall.Clip> clips = VideoWall.clips(c);
        if (clips.isEmpty() || WP_VIDEO.values.length == clips.size() + 1) return;
        String[] v = new String[clips.size() + 1], l = new String[clips.size() + 1];
        v[0] = "off";
        l[0] = "Off (photos)";
        for (int i = 0; i < clips.size(); i++) { v[i + 1] = clips.get(i).id; l[i + 1] = clips.get(i).title; }
        WP_VIDEO.values = v;
        WP_VIDEO.labels = l;
    }

    /** One photo chosen in the gallery, shown instead of a changing set (null: none). */
    static String pinnedPhoto(Context c) {
        return sp(c).getString(scoped(c, "wp_photo"), null);
    }

    static void pinPhoto(Context c, String id) {
        if (java.util.Objects.equals(id, pinnedPhoto(c))) return;
        if (id == null) sp(c).edit().remove(scoped(c, "wp_photo")).apply();
        else sp(c).edit().putString(scoped(c, "wp_photo"), id).apply();
        Store.changed("pref:wp_photo");
    }

    /** The stored name of a setting: the first profile keeps the plain name, so nothing is lost. */
    static String scoped(Context c, String key) {
        String p = currentId(c);
        return p.equals("me") ? key : p + "." + key;
    }

    static String get(Context c, Option o) {
        String v = sp(c).getString(o.perProfile ? scoped(c, o.key) : o.key, o.def());
        for (String ok : o.values) if (ok.equals(v)) return v;
        return o.def();
    }

    static boolean is(Context c, Option o, String value) { return get(c, o).equals(value); }

    static void set(Context c, Option o, String value) {
        sp(c).edit().putString(o.perProfile ? scoped(c, o.key) : o.key, value).apply();
        Store.changed("pref:" + o.key);
    }

    static String label(Context c, Option o) {
        String v = get(c, o);
        for (int i = 0; i < o.values.length; i++) if (o.values[i].equals(v)) return o.labels[i];
        return o.labels[0];
    }

    /** Step to the next (dir 1) or previous (dir -1) value. */
    static void step(Context c, Option o, int dir) {
        String v = get(c, o);
        int i = 0;
        for (int k = 0; k < o.values.length; k++) if (o.values[k].equals(v)) i = k;
        i = (i + dir + o.values.length) % o.values.length;
        set(c, o, o.values[i]);
    }

    /** Applied once at start-up (and after changes) to the drawing switches in Ui. */
    static void applyGlobals(Context c) {
        Ui.glassMode = is(c, GLASS, "clear") ? 1 : is(c, GLASS, "solid") ? 2 : is(c, GLASS, "liquid") ? 3 : is(c, GLASS, "solid3d") ? 4 : 0;
        Ui.glow = is(c, GLOW, "on");
        Ui.textScale = is(c, TEXT, "large") ? 1.15f : 1f;
        Ui.reduceMotion = is(c, MOTION, "reduced");
        Ui.sheen = !Ui.reduceMotion;
    }

    // ---------------------------------------------------------------- profiles

    static final int[] COLOURS = {0xFF6C8CFF, 0xFFFF7A6B, 0xFF4FD1A5, 0xFFFFC14D, 0xFFB98CFF, 0xFF4CC3FF};

    static final class Profile {
        String id, name;
        int color;
        boolean kids;
        int limitMin;           // 0 = no limit
        Set<String> allowed = new HashSet<>();

        JSONObject json() throws Exception {
            JSONArray a = new JSONArray();
            for (String s : allowed) a.put(s);
            return new JSONObject().put("id", id).put("name", name).put("color", color).put("kids", kids)
                    .put("limit", limitMin).put("allowed", a);
        }

        static Profile from(JSONObject o) {
            Profile p = new Profile();
            p.id = o.optString("id", "me");
            p.name = o.optString("name", "Me");
            p.color = o.optInt("color", COLOURS[0]);
            p.kids = o.optBoolean("kids");
            p.limitMin = o.optInt("limit");
            JSONArray a = o.optJSONArray("allowed");
            for (int i = 0; a != null && i < a.length(); i++) p.allowed.add(a.optString(i));
            return p;
        }

        String initial() { return name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.getDefault()); }
    }

    static List<Profile> profiles(Context c) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("profiles", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Profile.from(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        boolean hasMe = false;
        for (Profile p : out) hasMe |= p.id.equals("me");
        if (!hasMe) {
            Profile me = new Profile();
            me.id = "me";
            me.name = "Me";
            me.color = COLOURS[0];
            out.add(0, me);
        }
        return out;
    }

    static void saveProfiles(Context c, List<Profile> list) {
        JSONArray a = new JSONArray();
        try { for (Profile p : list) a.put(p.json()); } catch (Exception ignored) { }
        sp(c).edit().putString("profiles", a.toString()).apply();
        Store.changed("profiles");
    }

    static String currentId(Context c) {
        return sp(c).getString("profile", "me");
    }

    static Profile current(Context c) {
        String id = currentId(c);
        for (Profile p : profiles(c)) if (p.id.equals(id)) return p;
        return profiles(c).get(0);
    }

    static void setCurrent(Context c, String id) {
        sp(c).edit().putString("profile", id).apply();
        Store.changed("profile");
    }

    static boolean kidsNow(Context c) { return current(c).kids; }

    static Profile add(Context c, String name, boolean kids) {
        List<Profile> list = profiles(c);
        Profile p = new Profile();
        p.id = "p" + Long.toString(System.currentTimeMillis(), 36);
        p.name = name;
        p.kids = kids;
        p.color = COLOURS[list.size() % COLOURS.length];
        if (kids) p.limitMin = 120;
        list.add(p);
        saveProfiles(c, list);
        return p;
    }

    static void update(Context c, Profile changed) {
        List<Profile> list = profiles(c);
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(changed.id)) list.set(i, changed);
        saveProfiles(c, list);
    }

    static void delete(Context c, String id) {
        if (id.equals("me")) return;
        List<Profile> list = profiles(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(id)) list.remove(i);
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : sp(c).getAll().keySet()) if (k.startsWith(id + ".")) e.remove(k);
        e.apply();
        saveProfiles(c, list);
        if (currentId(c).equals(id)) setCurrent(c, "me");
    }

    // ---------------------------------------------------------------- parent PIN and kids time

    static String pin(Context c) { return sp(c).getString("parent_pin", null); }

    static void setPin(Context c, String pin) { sp(c).edit().putString("parent_pin", pin).apply(); }

    private static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()); }

    static long usedToday(Context c, String id) { return sp(c).getLong("used." + today() + "." + id, 0); }

    static void addUsed(Context c, String id, long ms) {
        if (ms <= 0) return;
        String k = "used." + today() + "." + id;
        sp(c).edit().putLong(k, sp(c).getLong(k, 0) + ms).apply();
    }

    /** Minutes left today, or -1 when there's no limit. */
    static long leftMs(Context c, Profile p) {
        if (!p.kids || p.limitMin <= 0) return -1;
        return Math.max(0, p.limitMin * 60_000L - usedToday(c, p.id));
    }

    static String leftText(long ms) {
        if (ms < 0) return "";
        if (ms == 0) return "No time left today";
        long m = (ms + 59_999) / 60_000;
        return (m >= 60 ? (m / 60) + " h " + (m % 60 > 0 ? (m % 60) + " m" : "") : m + " m").trim() + " left today";
    }
}
