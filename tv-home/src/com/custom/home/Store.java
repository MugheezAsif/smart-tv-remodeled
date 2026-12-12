package com.custom.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Settings shared by the widgets and the phone page: city, notes, countdown, world clocks.
 * Anything that changes calls the listeners on the main thread. Damaged values fall back to
 * defaults instead of crashing.
 */
final class Store {
    private Store() {}

    static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "home-bg");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    static final Handler UI = new Handler(Looper.getMainLooper());

    interface Listener { void onStoreChanged(String what); }

    private static final List<Listener> LISTENERS = new ArrayList<>();

    static void listen(Listener l) { if (!LISTENERS.contains(l)) LISTENERS.add(l); }

    static void unlisten(Listener l) { LISTENERS.remove(l); }

    static void changed(final String what) {
        UI.post(() -> {
            for (Listener l : new ArrayList<>(LISTENERS)) {
                try { l.onStoreChanged(what); } catch (Throwable ignored) { }
            }
        });
    }

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("home", Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- city

    static final class City {
        final String name;
        final double lat, lon;
        City(String name, double lat, double lon) { this.name = name; this.lat = lat; this.lon = lon; }
    }

    /** Until a city is chosen on the phone, the TV's own time zone picks one. */
    static City city(Context c) {
        SharedPreferences p = prefs(c);
        String n = p.getString("city_name", null);
        if (n != null) {
            return new City(n, Double.longBitsToDouble(p.getLong("city_lat", 0)), Double.longBitsToDouble(p.getLong("city_lon", 0)));
        }
        return cityFromTimeZone();
    }

    static boolean cityChosen(Context c) { return prefs(c).contains("city_name"); }

    static void setCity(Context c, City city) {
        prefs(c).edit().putString("city_name", city.name)
                .putLong("city_lat", Double.doubleToLongBits(city.lat))
                .putLong("city_lon", Double.doubleToLongBits(city.lon))
                .remove("weather_cache").remove("air_cache").apply();
        changed("city");
    }

    private static City cityFromTimeZone() {
        String id = TimeZone.getDefault().getID();
        String[][] known = {
                {"Asia/Karachi", "Karachi", "24.86", "67.01"}, {"Asia/Dubai", "Dubai", "25.20", "55.27"},
                {"Asia/Kolkata", "Delhi", "28.61", "77.21"}, {"Europe/London", "London", "51.51", "-0.13"},
                {"America/New_York", "New York", "40.71", "-74.01"}, {"Asia/Riyadh", "Riyadh", "24.71", "46.68"},
        };
        for (String[] k : known) if (k[0].equals(id)) return new City(k[1], Double.parseDouble(k[2]), Double.parseDouble(k[3]));
        String name = id.contains("/") ? id.substring(id.lastIndexOf('/') + 1).replace('_', ' ') : "Karachi";
        return new City(name, 24.86, 67.01);
    }

    // ---------------------------------------------------------------- notes

    static final class Note {
        final String text, from;
        final long at;
        Note(String text, String from, long at) { this.text = text; this.from = from; this.at = at; }
    }

    static List<Note> notes(Context c) {
        List<Note> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("notes", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Note(o.optString("t"), o.optString("f"), o.optLong("at")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void addNote(Context c, String text, String from) {
        List<Note> list = notes(c);
        list.add(0, new Note(text, from, System.currentTimeMillis()));
        JSONArray a = new JSONArray();
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            Note n = list.get(i);
            try { a.put(new JSONObject().put("t", n.text).put("f", n.from).put("at", n.at)); } catch (Exception ignored) { }
        }
        prefs(c).edit().putString("notes", a.toString()).apply();
        changed("note");
    }

    static void clearNotes(Context c) {
        prefs(c).edit().remove("notes").apply();
        changed("note");
    }

    // ---------------------------------------------------------------- countdown

    /** Label and day (as yyyy-MM-dd), or null. */
    static String[] countdown(Context c) {
        SharedPreferences p = prefs(c);
        String l = p.getString("cd_label", null), d = p.getString("cd_date", null);
        return l == null || d == null ? null : new String[]{l, d};
    }

    static void setCountdown(Context c, String label, String date) {
        prefs(c).edit().putString("cd_label", label).putString("cd_date", date).apply();
        changed("countdown");
    }

    // ---------------------------------------------------------------- world clocks

    static String[] worldClocks(Context c) {
        SharedPreferences p = prefs(c);
        return new String[]{p.getString("wc1", "Europe/London"), p.getString("wc2", "America/New_York")};
    }

    static void setWorldClocks(Context c, String a, String b) {
        prefs(c).edit().putString("wc1", a).putString("wc2", b).apply();
        changed("clocks");
    }

    // ---------------------------------------------------------------- network

    /** GET a small JSON document (weather, city search). Called on BG only. */
    static JSONObject getJson(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(10000);
        h.setRequestProperty("User-Agent", "TVHome/1.0");
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = new BufferedInputStream(h.getInputStream());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 512 * 1024) throw new Exception("too large");
            }
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            h.disconnect();
        }
    }
}
