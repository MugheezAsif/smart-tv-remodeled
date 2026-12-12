package com.custom.home;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Crash safety. Every crash is recorded before the app dies. Two crashes within a minute
 * means the next start uses the plain safe-mode screen, so the TV can never get stuck.
 */
public class HomeApp extends Application {

    static final long WINDOW_MS = 60_000;

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                recordCrash(this, e);
            } catch (Throwable ignored) {
                // never fail while failing
            }
            if (previous != null) previous.uncaughtException(t, e);
        });
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("safety", Context.MODE_PRIVATE);
    }

    static void recordCrash(Context c, Throwable e) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long last = p.getLong("crash1", 0);
        String where = e.getClass().getSimpleName() + ": " + e.getMessage();
        p.edit().putLong("crash2", last).putLong("crash1", now).putString("lastCrash", where).commit();
    }

    static boolean inSafeMode(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("forceSafe", false)) return true;
        long a = p.getLong("crash1", 0), b = p.getLong("crash2", 0);
        return a > 0 && b > 0 && a - b < WINDOW_MS && System.currentTimeMillis() - a < 10 * WINDOW_MS;
    }

    static String lastCrash(Context c) {
        return prefs(c).getString("lastCrash", "");
    }

    /** Called after the normal screen has run for a minute without trouble. */
    static void clearCrashes(Context c) {
        prefs(c).edit().remove("crash1").remove("crash2").remove("forceSafe").apply();
    }
}
