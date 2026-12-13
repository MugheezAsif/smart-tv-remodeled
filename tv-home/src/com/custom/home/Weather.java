package com.custom.home;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Weather and air quality from Open-Meteo (free, no account). Results are cached with their time,
 * so the widgets still show the last reading, marked as old, when the internet is down.
 */
final class Weather {
    private Weather() {}

    static final long FRESH_MS = 30 * 60_000L;

    static final class Now {
        double temp, feels;
        int code;
        boolean day;
        long fetched;
        double[] max = new double[0], min = new double[0];
        int[] codes = new int[0];
        String[] days = new String[0];
        /** Next few hours, starting with the current one ("Now"). Empty for an old cached reading. */
        String[] hours = new String[0];
        double[] hourTemps = new double[0];
        int[] hourCodes = new int[0];
        boolean[] hourDay = new boolean[0];
        int humidity = -1;
        double wind = -1;
    }

    static final class Air {
        int aqi;
        double pm25;
        long fetched;
    }

    private static boolean loading, loadingAir;

    static Now cached(Context c) {
        try {
            String s = Store.prefs(c).getString("weather_cache", null);
            return s == null ? null : parse(new JSONObject(s));
        } catch (Exception e) {
            return null;
        }
    }

    static Air cachedAir(Context c) {
        try {
            String s = Store.prefs(c).getString("air_cache", null);
            if (s == null) return null;
            JSONObject o = new JSONObject(s);
            Air a = new Air();
            JSONObject cur = o.getJSONObject("current");
            a.aqi = cur.getInt("us_aqi");
            a.pm25 = cur.optDouble("pm2_5", 0);
            a.fetched = o.optLong("_fetched");
            return a;
        } catch (Exception e) {
            return null;
        }
    }

    /** Fetch again if the cached reading is older than 30 minutes. Listeners hear "weather". */
    static void refresh(final Context c, boolean force) {
        final Context app = c.getApplicationContext();
        Now n = cached(app);
        if (!loading && (force || n == null || System.currentTimeMillis() - n.fetched > FRESH_MS)) {
            loading = true;
            final Store.City city = Store.city(app);
            Store.BG.execute(() -> {
                try {
                    JSONObject o = Store.getJson(String.format(Locale.ROOT,
                            "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                                    + "&current=temperature_2m,weather_code,is_day,apparent_temperature,relative_humidity_2m,wind_speed_10m"
                                    + "&hourly=temperature_2m,weather_code,is_day"
                                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=5",
                            city.lat, city.lon));
                    o.put("_fetched", System.currentTimeMillis());
                    parse(o);   // only store what parses
                    Store.prefs(app).edit().putString("weather_cache", o.toString()).apply();
                } catch (Exception ignored) {
                    // keep the old reading
                } finally {
                    Store.UI.post(() -> loading = false);
                    Store.changed("weather");
                }
            });
        }
        Air a = cachedAir(app);
        if (!loadingAir && (force || a == null || System.currentTimeMillis() - a.fetched > FRESH_MS * 2)) {
            loadingAir = true;
            final Store.City city = Store.city(app);
            Store.BG.execute(() -> {
                try {
                    JSONObject o = Store.getJson(String.format(Locale.ROOT,
                            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.3f&longitude=%.3f&current=us_aqi,pm2_5",
                            city.lat, city.lon));
                    o.put("_fetched", System.currentTimeMillis());
                    o.getJSONObject("current").getInt("us_aqi");
                    Store.prefs(app).edit().putString("air_cache", o.toString()).apply();
                } catch (Exception ignored) {
                } finally {
                    Store.UI.post(() -> loadingAir = false);
                    Store.changed("air");
                }
            });
        }
    }

    private static Now parse(JSONObject o) throws Exception {
        Now n = new Now();
        JSONObject cur = o.getJSONObject("current");
        n.temp = cur.getDouble("temperature_2m");
        n.feels = cur.optDouble("apparent_temperature", n.temp);
        n.code = cur.getInt("weather_code");
        n.day = cur.optInt("is_day", 1) == 1;
        n.fetched = o.optLong("_fetched");
        n.humidity = cur.optInt("relative_humidity_2m", -1);
        n.wind = cur.optDouble("wind_speed_10m", -1);
        JSONObject hr = o.optJSONObject("hourly");
        String now = cur.optString("time", "");
        if (hr != null && now.length() >= 13) {
            JSONArray ht = hr.getJSONArray("time"), tt = hr.getJSONArray("temperature_2m"), hc = hr.getJSONArray("weather_code");
            JSONArray hd = hr.optJSONArray("is_day");
            String hour = now.substring(0, 13);          // "2026-12-13T20"
            int start = -1;
            for (int i = 0; i < ht.length(); i++) if (ht.getString(i).startsWith(hour)) { start = i; break; }
            if (start >= 0) {
                int len = Math.min(6, ht.length() - start);
                n.hours = new String[len];
                n.hourTemps = new double[len];
                n.hourCodes = new int[len];
                n.hourDay = new boolean[len];
                for (int k = 0; k < len; k++) {
                    String t = ht.getString(start + k);
                    n.hours[k] = t.length() >= 16 ? t.substring(11, 13) : "";
                    n.hourTemps[k] = tt.getDouble(start + k);
                    n.hourCodes[k] = hc.getInt(start + k);
                    n.hourDay[k] = hd == null || hd.optInt(start + k, 1) == 1;
                }
            }
        }
        JSONObject d = o.optJSONObject("daily");
        if (d != null) {
            JSONArray mx = d.getJSONArray("temperature_2m_max"), mn = d.getJSONArray("temperature_2m_min");
            JSONArray cd = d.getJSONArray("weather_code"), t = d.getJSONArray("time");
            int len = Math.min(Math.min(mx.length(), mn.length()), Math.min(cd.length(), t.length()));
            n.max = new double[len];
            n.min = new double[len];
            n.codes = new int[len];
            n.days = new String[len];
            for (int i = 0; i < len; i++) {
                n.max[i] = mx.getDouble(i);
                n.min[i] = mn.getDouble(i);
                n.codes[i] = cd.getInt(i);
                n.days[i] = t.getString(i);
            }
        }
        return n;
    }

    /** WMO weather code in words. */
    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code == 1) return "Mostly clear";
        if (code == 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return code >= 65 ? "Heavy rain" : "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code >= 85 && code <= 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "—";
    }

    static String aqiWord(int aqi) {
        if (aqi <= 50) return "Good";
        if (aqi <= 100) return "Moderate";
        if (aqi <= 150) return "Unhealthy for some";
        if (aqi <= 200) return "Unhealthy";
        if (aqi <= 300) return "Very unhealthy";
        return "Hazardous";
    }

    static int aqiColor(int aqi) {
        if (aqi <= 50) return 0xFF4ADE80;
        if (aqi <= 100) return 0xFFFACC15;
        if (aqi <= 150) return 0xFFFB923C;
        if (aqi <= 200) return 0xFFF87171;
        if (aqi <= 300) return 0xFFC084FC;
        return 0xFFB91C1C;
    }

    static String deg(double t) {
        return Math.round(t) + "°";
    }
}
