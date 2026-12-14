package com.custom.home;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/**
 * The home helper. It runs alongside every app and does four things:
 * the remote's settings key opens our quick panel; eye comfort lays a dim, warm layer over the
 * picture; the sleep timer turns the TV off; kids profiles stay inside their apps and time.
 * It never reads what is on screen: it only hears which app came to the front.
 */
public class TvService extends AccessibilityService implements Store.Listener {

    static TvService instance;
    static boolean DEBUG_KEYS = false;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View eye;
    private FrameLayout panelHost, timesUp, notice;
    private QuickPanel panel;
    private PinPad pad;
    private long lastTick;
    private long sleepAt;          // elapsed-realtime when the TV should sleep, 0 = off
    private int sleepMinutes;
    private Set<String> launchable;
    private long launchableAt;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            onTick();
            h.postDelayed(this, 30_000);
        }
    };

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                Store.prefs(c).edit().putBoolean("ask_who", true).apply();
                lastTick = SystemClock.elapsedRealtime();
            } else {
                closePanel();
                cancelSleep();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        instance = this;
        Ui.init(this);
        Prefs.applyGlobals(this);
        prepareNextPanel();   // so the first opening is quick too
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Store.listen(this);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screen, f);
        lastTick = SystemClock.elapsedRealtime();
        updateEye();
        h.post(tick);
        android.util.Log.d("TvService", "connected flags=" + getServiceInfo().flags);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
        Store.unlisten(this);
        try { unregisterReceiver(screen); } catch (Exception ignored) { }
        h.removeCallbacksAndMessages(null);
        removeView(eye);
        removeView(panelHost);
        removeView(timesUp);
        removeView(notice);
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onStoreChanged(String what) {
        if (what.startsWith("pref:eye") || what.equals("city")) updateEye();
        if (what.equals("profile")) {
            lastTick = SystemClock.elapsedRealtime();
            onTick();
            if (!Prefs.kidsNow(this)) hideTimesUp();
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int c = e.getKeyCode();
        if (android.util.Log.isLoggable("TvService", android.util.Log.DEBUG) || DEBUG_KEYS)
            android.util.Log.d("TvService", "key " + KeyEvent.keyCodeToString(c) + " " + e.getAction());
        if (c == KeyEvent.KEYCODE_HOME && panelHost != null && panelHost.getParent() != null) {
            // The remote's Home button closes quick settings too, then goes Home as usual.
            if (e.getAction() == KeyEvent.ACTION_DOWN) closePanel();
            return false;
        }
        if (isPanelKey(-1) && c == dashKey) {
            // The remote's TCL home button: go to our Home (closing the panel if it is open).
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (panelHost != null && panelHost.getParent() != null) closePanel();
                performGlobalAction(GLOBAL_ACTION_HOME);
            }
            return true;
        }
        boolean panelKey = isPanelKey(c);
        if (!panelKey) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (panelHost != null && panelHost.getParent() != null) closePanel();
            else if (timesUp == null || timesUp.getParent() == null) openPanel();
        }
        return true;   // both halves of the press are ours
    }

    private static int dashKey = -2, quickKey = -2;

    /**
     * Android switches this service off now and then (after an app update or a force stop), and
     * then the remote's settings button no longer opens quick settings. Home calls this when it
     * comes to the front and switches the service back on (needs WRITE_SECURE_SETTINGS, granted
     * once over adb).
     */
    static void ensureEnabled(android.content.Context c) {
        try {
            String me = new android.content.ComponentName(c, TvService.class).flattenToString();
            android.content.ContentResolver r = c.getContentResolver();
            String on = android.provider.Settings.Secure.getString(r, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            boolean listed = false;
            if (on != null) for (String s : on.split(":")) if (s.equalsIgnoreCase(me)) listed = true;
            boolean master = android.provider.Settings.Secure.getInt(r, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1;
            if (listed && master) return;
            if (!listed) android.provider.Settings.Secure.putString(r, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    on == null || on.isEmpty() ? me : on + ":" + me);
            android.provider.Settings.Secure.putInt(r, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            android.util.Log.i("TvService", "switched the service back on");
        } catch (Throwable e) {
            android.util.Log.w("TvService", "could not switch the service on", e);
        }
    }

    /** The remote's settings (gear) button, which this TV reports as NOTIFICATION, its quick menu key, or Settings. */
    static boolean isPanelKey(int c) {
        if (dashKey == -2) {
            dashKey = KeyEvent.keyCodeFromString("KEYCODE_TCL_DASHBOARD");
            quickKey = KeyEvent.keyCodeFromString("KEYCODE_TCL_QUICK_MENU");
        }
        return c == KeyEvent.KEYCODE_SETTINGS || c == KeyEvent.KEYCODE_NOTIFICATION || (c > 0 && c == quickKey);
    }

    // ---------------------------------------------------------------- windows

    private WindowManager.LayoutParams overlay(boolean focusable) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | (focusable ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    private void removeView(View v) {
        if (v == null || v.getParent() == null) return;
        try { wm.removeViewImmediate(v); } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- quick panel

    /** A panel built ahead of time while the TV was idle, so opening only has to show it. */
    private FrameLayout readyHost;
    private QuickPanel readyPanel;
    private PinPad readyPad;

    private void prepareNextPanel() {
        if (readyHost != null) return;
        android.os.Looper.myQueue().addIdleHandler(() -> {
            if (readyHost != null || (panelHost != null && panelHost.getParent() != null)) return false;
            try {
                readyHost = newPanelHost();
                readyPanel = new QuickPanel(this);
                readyHost.addView(readyPanel, new FrameLayout.LayoutParams(-1, -1));
                readyPad = new PinPad(this);
                readyHost.addView(readyPad, new FrameLayout.LayoutParams(-1, -1));
            } catch (Throwable e) {
                readyHost = null;
            }
            return false;
        });
    }

    private FrameLayout newPanelHost() {
        return new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (pad != null && pad.isShowing()) return pad.dispatchKeyEvent(e);
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    closePanel();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
    }

    void openPanel() {
        if (panelHost != null && panelHost.getParent() != null) return;
        try {
            if (readyHost != null) {
                panelHost = readyHost;
                panel = readyPanel;
                pad = readyPad;
                readyHost = null;
            } else {
                panelHost = newPanelHost();
                panel = new QuickPanel(this);
                panelHost.addView(panel, new FrameLayout.LayoutParams(-1, -1));
                pad = new PinPad(this);
                panelHost.addView(pad, new FrameLayout.LayoutParams(-1, -1));
            }
            wm.addView(panelHost, overlay(true));
            panel.enter();
        } catch (Throwable e) {
            android.util.Log.w("TvService", "quick panel failed", e);
            removeView(panelHost);
            panelHost = null;
        }
    }

    void closePanel() {
        if (panelHost == null || panelHost.getParent() == null) return;
        final View host = panelHost;
        if (panel != null) panel.exit(() -> { removeView(host); prepareNextPanel(); });
        else { removeView(host); prepareNextPanel(); }
    }

    PinPad pad() { return pad; }

    /** Open something in Home (Inputs, Customise, Who's watching), closing the panel. */
    void openInHome(String page) {
        closePanel();
        Intent i = new Intent(this, HomeActivity.class).putExtra("open", page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try { startActivity(i); } catch (Exception ignored) { }
    }

    /** Open one page of the TV's own settings (Wi‑Fi, Bluetooth), closing the panel. */
    void openSettings(String action) {
        closePanel();
        try {
            startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            openTvSettings();
        }
    }

    void openTvSettings() {
        closePanel();
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- eye comfort

    static boolean eyeOnNow(Context c) {
        String mode = Prefs.get(c, Prefs.EYE);
        if (mode.equals("always")) return true;
        if (!mode.equals("sunset")) return false;
        Store.City city = Store.city(c);
        Calendar now = Calendar.getInstance();
        int[] sun = Sky.sunTimes(now, city.lat, city.lon);
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int rise = sun[0] < 0 ? 6 * 60 : sun[0], set = sun[1] < 0 ? 18 * 60 : sun[1];
        return m >= set || m < rise;
    }

    /** Colour of the eye comfort layer: dims a little and takes away some blue, blacks stay black. */
    static int eyeColor(Context c) {
        String w = Prefs.get(c, Prefs.EYE_WARMTH);
        if (w.equals("low")) return 0x2E2A1200;
        if (w.equals("high")) return 0x66331400;
        return 0x4A2E1300;
    }

    private void updateEye() {
        boolean on = eyeOnNow(this);
        if (on) {
            int color = eyeColor(this);
            if (eye == null) {
                eye = new View(this);
                eye.setBackgroundColor(color);
                WindowManager.LayoutParams lp = overlay(false);
                lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                try {
                    wm.addView(eye, lp);
                    eye.setAlpha(0f);
                    eye.animate().alpha(1f).setDuration(2500).start();
                } catch (Exception e) {
                    eye = null;
                }
            } else {
                eye.setBackgroundColor(color);
            }
        } else if (eye != null) {
            final View v = eye;
            eye = null;
            v.animate().alpha(0f).setDuration(1200).withEndAction(() -> removeView(v)).start();
        }
    }

    // ---------------------------------------------------------------- sleep timer

    void setSleep(int minutes) {
        sleepMinutes = minutes;
        sleepAt = minutes <= 0 ? 0 : SystemClock.elapsedRealtime() + minutes * 60_000L;
        h.removeCallbacks(sleepWarn);
        h.removeCallbacks(sleepNow);
        hideNotice();
        if (sleepAt > 0) {
            h.postDelayed(sleepWarn, Math.max(0, minutes * 60_000L - 60_000L));
            h.postDelayed(sleepNow, minutes * 60_000L);
        }
    }

    void cancelSleep() { setSleep(0); }

    int sleepMinutes() { return sleepMinutes; }

    /** Minutes left on the sleep timer, or 0 when it is off. */
    int sleepLeft() {
        if (sleepAt == 0) return 0;
        return (int) Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000);
    }

    private final Runnable sleepWarn = () -> showNotice("The TV turns off in a minute", "Press OK to keep watching", this::cancelSleep);

    private final Runnable sleepNow = () -> {
        hideNotice();
        sleepAt = 0;
        sleepMinutes = 0;
        goToSleep();
    };

    /** Turn the screen off the way the power button does. */
    void goToSleep() {
        if (!Admin.sleepNow(this)) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    /** A small card at the bottom; OK runs the action and closes it. Other keys pass through. */
    private void showNotice(String title, String sub, final Runnable onOk) {
        hideNotice();
        notice = new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                int c = e.getKeyCode();
                if (c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER || c == KeyEvent.KEYCODE_BACK) {
                    if (e.getAction() == KeyEvent.ACTION_UP) {
                        if (c != KeyEvent.KEYCODE_BACK && onOk != null) onOk.run();
                        hideNotice();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(22), Ui.dp(14), Ui.dp(22), Ui.dp(14));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Ui.dp(18));
        bg.setColor(0xF2161A22);
        bg.setStroke(Math.max(1, Ui.dp(0.5f)), 0x26FFFFFF);
        card.setBackground(bg);
        TextView t = new TextView(this);
        t.setText(title);
        Ui.text(t, 15, 600, Ui.INK);
        TextView s = new TextView(this);
        s.setText(sub);
        Ui.text(s, 12, 500, Ui.INK_MUTE);
        s.setPadding(0, Ui.dp(4), 0, 0);
        card.addView(t);
        card.addView(s);
        notice.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Ui.dp(48);
        try {
            wm.addView(notice, lp);
            card.setAlpha(0f);
            card.setTranslationY(Ui.dp(16));
            card.animate().alpha(1f).translationY(0).setDuration(320).setInterpolator(Page.EASE).start();
        } catch (Exception e) {
            notice = null;
        }
    }

    private void hideNotice() {
        removeView(notice);
        notice = null;
    }

    // ---------------------------------------------------------------- kids

    private void onTick() {
        long now = SystemClock.elapsedRealtime();
        long dt = Math.min(60_000, now - lastTick);
        lastTick = now;
        updateEye();
        Prefs.Profile p = Prefs.current(this);
        if (!p.kids) return;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || !pm.isInteractive()) return;
        Prefs.addUsed(this, p.id, dt);
        if (Prefs.leftMs(this, p) == 0) showTimesUp(p);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String pkg = e.getPackageName().toString();
        if (pkg.equals(getPackageName())) return;
        Prefs.Profile p = Prefs.current(this);
        if (!p.kids) return;
        if (Prefs.leftMs(this, p) == 0) { showTimesUp(p); return; }
        if (p.allowed.contains(pkg)) return;
        boolean blocked = pkg.equals("com.android.tv.settings") || pkg.equals("com.android.vending") || launchable().contains(pkg);
        if (!blocked) return;
        pauseMedia();
        performGlobalAction(GLOBAL_ACTION_HOME);
        Store.prefs(this).edit().putString("kids_blocked", pkg).apply();
        Store.changed("kids_blocked");
    }

    private Set<String> launchable() {
        if (launchable != null && SystemClock.elapsedRealtime() - launchableAt < 300_000) return launchable;
        Set<String> s = new HashSet<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo r : getPackageManager().queryIntentActivities(i, 0)) s.add(r.activityInfo.packageName);
        }
        s.remove(getPackageName());
        launchable = s;
        launchableAt = SystemClock.elapsedRealtime();
        return s;
    }

    private void pauseMedia() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
    }

    private void showTimesUp(final Prefs.Profile p) {
        if (timesUp != null && timesUp.getParent() != null) return;
        closePanel();
        pauseMedia();
        performGlobalAction(GLOBAL_ACTION_HOME);
        final PinPad tpad = new PinPad(this);
        timesUp = new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (tpad.isShowing()) return tpad.dispatchKeyEvent(e);
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return true;   // can't be dismissed
                return super.dispatchKeyEvent(e);
            }
        };
        timesUp.setBackgroundColor(0xF20B0D12);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView moon = new TextView(this);
        moon.setText("☾");
        Ui.text(moon, 48, 300, 0xFFFFC56B);
        moon.setGravity(Gravity.CENTER);
        TextView t = new TextView(this);
        t.setText("That's all the TV for today, " + p.name);
        Ui.text(t, 26, 400, Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(10), 0, Ui.dp(6));
        TextView s = new TextView(this);
        s.setText("More time tomorrow. A grown-up can add time with the parent PIN.");
        Ui.text(s, 14, 500, Ui.INK_MUTE);
        s.setGravity(Gravity.CENTER);
        col.addView(moon);
        col.addView(t);
        col.addView(s);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, Ui.dp(26), 0, 0);
        TextView more = QuickPanel.pill(this, "Add 30 minutes");
        TextView swap = QuickPanel.pill(this, "Switch person");
        buttons.addView(more);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(12);
        buttons.addView(swap, lp);
        col.addView(buttons);
        timesUp.addView(col, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        timesUp.addView(tpad, new FrameLayout.LayoutParams(-1, -1));
        more.setOnClickListener(v -> PinPad.guard(tpad, this, "Parent PIN to add 30 minutes", () -> {
            Prefs.addUsed(this, p.id, -30 * 60_000L);
            hideTimesUp();
        }));
        swap.setOnClickListener(v -> {
            hideTimesUp();
            openInHome("who");
        });
        try {
            wm.addView(timesUp, overlay(true));
            timesUp.setAlpha(0f);
            timesUp.animate().alpha(1f).setDuration(500).start();
            more.requestFocus();
        } catch (Exception e) {
            timesUp = null;
        }
    }

    private void hideTimesUp() {
        removeView(timesUp);
        timesUp = null;
    }

    boolean timesUpShowing() { return timesUp != null && timesUp.getParent() != null; }
}
