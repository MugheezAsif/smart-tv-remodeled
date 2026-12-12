package com.custom.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.service.dreams.DreamService;

/**
 * Art mode as the TV's screensaver. Android starts it after the TV has been left alone for the
 * time set in the TV's own settings (10 minutes here); any button ends it.
 */
public class ArtDream extends DreamService {

    private ArtView art;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);   // any button wakes the TV straight back to what was on screen
        setFullscreen(true);
        setScreenBright(true);
        ArtView.forceNight = false;
        art = new ArtView(this);
        setContentView(art);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (art != null) art.start();
    }

    @Override
    public void onDreamingStopped() {
        super.onDreamingStopped();
        if (art != null) art.stop();
    }

    @Override
    public void onDetachedFromWindow() {
        if (art != null) art.release();
        art = null;
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------- choosing the screensaver

    static final String KEY = "screensaver_components";

    /**
     * Makes art mode the TV's screensaver, or puts back the one the TV had before. Needs the
     * "write secure settings" permission, granted once over ADB; without it nothing changes and
     * this returns false.
     */
    static boolean apply(Context c) {
        ComponentName me = new ComponentName(c, ArtDream.class);
        String mine = me.flattenToString();
        SharedPreferences p = Store.prefs(c);
        try {
            String now = Settings.Secure.getString(c.getContentResolver(), KEY);
            if (Prefs.is(c, Prefs.ART_SAVER, "on")) {
                if (mine.equals(now)) return true;
                if (now != null && !now.isEmpty()) p.edit().putString("saver_before", now).apply();
                return Settings.Secure.putString(c.getContentResolver(), KEY, mine);
            }
            if (!mine.equals(now)) return true;
            String before = p.getString("saver_before", null);
            return Settings.Secure.putString(c.getContentResolver(), KEY, before);
        } catch (SecurityException e) {
            return false;
        }
    }

    /** Whether the TV is set to show art mode when idle. */
    static boolean isActive(Context c) {
        String now = Settings.Secure.getString(c.getContentResolver(), KEY);
        return new ComponentName(c, ArtDream.class).flattenToString().equals(now);
    }
}
