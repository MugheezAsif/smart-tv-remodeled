package com.custom.home;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class HomeActivity extends Activity implements Apps.Listener, Page.Host, TopBar.Host,
        Widget.Host, WidgetsPage.Listener, Store.Listener, CustomisePage.Listener, ProfilesPage.Listener {

    private static float TILE_DP = 62f;   // a quarter smaller than the mockup's 82.6, by request
    /** Set before a restart for a new text size, so Customise opens again where it was. */
    private static boolean reopenCustomise;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Apps apps;
    private boolean safe;

    private FrameLayout root;
    private WallpaperView wallpaper;
    private GlowView glow;
    private FrameLayout home;
    /** Wallpaper, glow and Home together: shrinks into the preview while Customise is open. */
    private FrameLayout stage;
    private View backdrop;
    private LinearLayout clockBlock;
    private LinearLayout dock;
    private Glide.Horizontal dockScroll;
    private TextView focusHint, favLabel;
    private TextView focusTitle, greeting;
    private TopBar menu;
    private AppsPage appsPage;
    private InputsPage inputsPage;
    private PhonePage phonePage;
    private WidgetsPage widgetsPage;
    private CustomisePage customisePage;
    private GalleryPage galleryPage;
    private ProfilesPage profilesPage;
    private WhoView who;
    private PinPad pinPad;
    private TextView words;
    private View face;
    private boolean pendingRestart;
    private Page[] pages = new Page[0];
    private LinearLayout widgetCol;
    private final List<Widget> widgets = new ArrayList<>();
    private boolean firstWidgets = true;
    private long lastNoteSeen;
    private OptionsMenu options;
    private ToastView toast;
    private int lastDir;
    private String focusedPkg;
    private boolean resumed;
    /** Home is the screen in front (quick settings then uses the wallpaper glass). */
    static volatile boolean inFront;
    private boolean firstDock = true;
    private TileView moving;
    private long lastHomeIntent;

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (apps != null) apps.load();
        }
    };

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            updateGreeting();
            updateClockStyles();
            ui.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50);
        }
    };

    private final Runnable healthy = () -> HomeApp.clearCrashes(this);

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Ui.init(this);
        Prefs.loadVideoChoices(this);   // before anything reads the video wallpaper setting
        Prefs.applyGlobals(this);
        Sounds.configure(this);
        Sounds.stockClicks(this);
        TILE_DP = Prefs.is(this, Prefs.DOCK_SIZE, "compact") ? 49.5f : 62f;
        applyDebug(getIntent());
        safe = HomeApp.inSafeMode(this);
        apps = new Apps(this, ui, this);
        if (safe) buildSafeMode();
        else buildHome();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        apps.load();
        if (!safe) {
            requestHighRefreshRate();
            Store.listen(this);
            PhoneServer.start(this);
            List<Store.Note> n = Store.notes(this);
            lastNoteSeen = n.isEmpty() ? 0 : n.get(0).at;
            rebuildWidgets();
            // Once start-up has settled, draw each page once so its first opening is smooth.
            for (int i = 0; i < pages.length; i++) {
                final Page pg = pages[i];
                ui.postDelayed(() -> { if (!anyPageOpen()) pg.prewarm(); }, 6000 + i * 500L);
            }
            if (reopenCustomise) {
                reopenCustomise = false;
                ui.postDelayed(() -> { menu.pageOpening(); openPage(customisePage, TopBar.SETTINGS); }, 400);
            }
            handleOpenExtra(getIntent());
            ArtDream.apply(this);
            maybeIntro(getIntent().getBooleanExtra("intro", false));
        }
    }

    /** Performance test switches; only an intent with the "perf" extra changes them. */
    private static void applyDebug(Intent in) {
        if (in == null || !in.hasExtra("perf")) return;
        Ui.shadows = !in.getBooleanExtra("off_shadows", false);
        Ui.glow = !in.getBooleanExtra("off_glow", false);
        Ui.glass = !in.getBooleanExtra("off_glass", false);
        Ui.sheen = !in.getBooleanExtra("off_sheen", false);
        Ui.textShadow = !in.getBooleanExtra("off_textshadow", false);
        Ui.scrims = !in.getBooleanExtra("off_scrims", false);
    }

    // ---------------------------------------------------------------- 120 Hz

    /** Ask the display for its fastest mode at the current resolution while the home screen shows. */
    private void requestHighRefreshRate() {
        try {
            Display d = getWindowManager().getDefaultDisplay();
            Display.Mode cur = d.getMode();
            Display.Mode best = null;
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() != cur.getPhysicalWidth() || m.getPhysicalHeight() != cur.getPhysicalHeight()) continue;
                if (m.getRefreshRate() < 100f) continue;
                if (best == null || Math.abs(m.getRefreshRate() - 120f) < Math.abs(best.getRefreshRate() - 120f)) best = m;
            }
            if (best == null) return;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredDisplayModeId = best.getModeId();
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {
            // stays at the default rate
        }
    }

    // ---------------------------------------------------------------- layout

    private void buildHome() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BASE);

        wallpaper = new WallpaperView(this);
        root.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        // Shade at the top-left and bottom so text stays readable on any photo. It is painted
        // into each photo as it loads (sizes are fractions of the 960 x 540 dp screen).
        wallpaper.shade = (c, w, h) -> {
            if (!Ui.scrims) return;
            android.graphics.Paint p = new android.graphics.Paint();
            p.setShader(new android.graphics.LinearGradient(0, 0, w * 520f / 960, 0, new int[]{0x99000000, 0x40000000, 0},
                    null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w * 520f / 960, h, p);
            p.setShader(new android.graphics.LinearGradient(0, h, 0, h - h * 240f / 540, new int[]{0xCC000000, 0x66000000, 0},
                    null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, h - h * 240f / 540, w, h, p);
        };

        applyWallpaperPrefs();

        glow = new GlowView(this);
        glow.enabled = Ui.glow;
        root.addView(glow, new FrameLayout.LayoutParams(-1, Ui.dp(220), Gravity.BOTTOM));

        home = new FrameLayout(this);
        home.setClipChildren(false);
        home.setClipToPadding(false);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.leftMargin = Ui.dp(Ui.CONTENT_X);
        lp.topMargin = Ui.dp(88);   // digits start at 10.5 % of the width, like the mockup
        clockBlock = clockBlock();
        home.addView(clockBlock, lp);
        home.addView(dockBlock(), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        Widget.applySize(this);
        widgetCol = new LinearLayout(this);
        widgetCol.setOrientation(LinearLayout.VERTICAL);
        widgetCol.setClipChildren(false);
        widgetCol.setClipToPadding(false);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(Ui.dp(Widget.WIDTH_DP), -2, Gravity.TOP | Gravity.END);
        wlp.rightMargin = Ui.dp(48);
        wlp.topMargin = Ui.dp(100.8f);
        home.addView(widgetCol, wlp);


        // Put wallpaper, glow and Home on one stage, over a dimmed, blurred copy of the wallpaper.
        stage = new FrameLayout(this);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        for (View v : new View[]{wallpaper, glow, home}) {
            ViewGroup.LayoutParams vlp = v.getLayoutParams();
            root.removeView(v);
            stage.addView(v, vlp);
        }
        final float previewR = Ui.dp(11.5f) / (CustomisePage.PREVIEW_W / 960f);
        stage.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), previewR);
            }
        });
        backdrop = new GlassView(this, 0, GlassView.DEEP);
        backdrop.setVisibility(View.GONE);
        root.addView(backdrop, 0, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, 1, new FrameLayout.LayoutParams(-1, -1));

        appsPage = new AppsPage(this, this);
        root.addView(appsPage, new FrameLayout.LayoutParams(-1, -1));
        inputsPage = new InputsPage(this, this);
        root.addView(inputsPage, new FrameLayout.LayoutParams(-1, -1));
        widgetsPage = new WidgetsPage(this, this, this);
        root.addView(widgetsPage, new FrameLayout.LayoutParams(-1, -1));
        phonePage = new PhonePage(this, this);
        root.addView(phonePage, new FrameLayout.LayoutParams(-1, -1));
        customisePage = new CustomisePage(this, this, this);
        root.addView(customisePage, new FrameLayout.LayoutParams(-1, -1));
        profilesPage = new ProfilesPage(this, this, this);
        root.addView(profilesPage, new FrameLayout.LayoutParams(-1, -1));
        galleryPage = new GalleryPage(this, this, this::say);
        root.addView(galleryPage, new FrameLayout.LayoutParams(-1, -1));
        pages = new Page[]{appsPage, inputsPage, widgetsPage, phonePage, customisePage, profilesPage, galleryPage};

        menu = new TopBar(this, this);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        applyPerson();

        options = new OptionsMenu(this);
        root.addView(options, new FrameLayout.LayoutParams(-1, -1));

        who = new WhoView(this);
        root.addView(who, new FrameLayout.LayoutParams(-1, -1));
        pinPad = new PinPad(this);
        root.addView(pinPad, new FrameLayout.LayoutParams(-1, -1));

        toast = new ToastView(this);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = Ui.dp(28);
        root.addView(toast, tlp);

        wallpaper.setListener(this::onWallpaper);
        setContentView(root);
        // Speed: the wallpaper view paints its own solid base under everything, so the window's
        // black background would be one more full-screen fill on every frame, never seen.
        getWindow().setBackgroundDrawable(null);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (was != null && now != null) Sounds.tick();
            // Android plays its own click on the view that gets focus (and on OK). With our
            // sounds on, silence that click so the two don't play over each other.
            if (now != null) now.setSoundEffectsEnabled(!Sounds.on);
            // The name under the clock belongs to the dock and widgets: hide it while the top bar is in use.
            boolean inBar = now != null && menu.isOpen();
            float a = inBar ? 0f : 1f;
            if (focusTitle.getAlpha() != a && focusTitle.animate() != null) {
                focusTitle.animate().alpha(a).setDuration(200).start();
                focusHint.animate().alpha(a).setDuration(200).start();
            }
        });
        widgetCol.setVisibility(Prefs.is(this, Prefs.WIDGETS_ON, "on") ? View.VISIBLE : View.GONE);
        applyHomeText();

        // Entrance: the clock fades up first, the dock follows (see rebuildDock).
        clockBlock.setAlpha(0f);
        clockBlock.setTranslationY(Ui.dp(12));
        clockBlock.animate().alpha(1f).translationY(0).setStartDelay(120).setDuration(700).setInterpolator(Page.EASE).start();
        menu.setAlpha(0f);
        menu.setTranslationY(-Ui.dp(10));
        menu.animate().alpha(1f).translationY(0).setStartDelay(260).setDuration(600).setInterpolator(Page.EASE).start();
    }

    private LinearLayout clockBlock() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // Wide enough for the longest date and greeting, even under the small analogue face.
        col.setMinimumWidth(Ui.dp(300));
        String style = Prefs.get(this, Prefs.CLOCK);
        String fmt = Prefs.get(this, Prefs.CLOCK_24);
        words = null;
        face = null;
        float k = Prefs.is(this, Prefs.CLOCK_SIZE, "small") ? 0.78f : Prefs.is(this, Prefs.CLOCK_SIZE, "large") ? 1.22f : 1f;
        int ink = clockInk(Prefs.get(this, Prefs.CLOCK_COLOUR));
        boolean digital = !style.equals("analogue") && !style.equals("words") && !style.equals("off");
        if (digital) {
            TextClock clock = new TextClock(this);
            boolean stacked = style.equals("stacked");
            String h12 = stacked ? "hh\nmm" : style.equals("seconds") ? "h:mm:ss" : "h:mm";
            String h24 = stacked ? "HH\nmm" : style.equals("seconds") ? "H:mm:ss" : "H:mm";
            clock.setFormat12Hour(fmt.equals("24") ? h24 : h12);
            clock.setFormat24Hour(fmt.equals("12") ? h12 : h24);
            switch (style) {
                case "stacked":
                    Ui.text(clock, 76 * k, 500, ink);
                    clock.setLineSpacing(0, 0.82f);
                    clock.setLetterSpacing(-0.02f);
                    break;
                case "bold":
                    Ui.text(clock, 84 * k, 800, ink);
                    clock.setLetterSpacing(-0.03f);
                    break;
                case "minimal":
                    Ui.text(clock, 54 * k, 300, ink);
                    clock.setLetterSpacing(0.02f);
                    break;
                case "seconds":
                    Ui.text(clock, 66 * k, 250, ink);
                    clock.setLetterSpacing(-0.02f);
                    clock.setFontFeatureSettings("tnum");   // digits keep their width as seconds tick
                    break;
                case "outline":
                    Ui.text(clock, 92 * k, 600, ink);
                    clock.setLetterSpacing(-0.02f);
                    clock.getPaint().setStyle(android.graphics.Paint.Style.STROKE);
                    clock.getPaint().setStrokeWidth(Ui.dp(1.4f));
                    break;
                default:
                    Ui.text(clock, 92 * k, 200, ink);   // 9.6 % of the screen width
                    clock.setLetterSpacing(-0.04f);
            }
            if (Ui.textShadow && !style.equals("outline")) clock.setShadowLayer(Ui.dp(14), 0, Ui.dp(2), 0x59000000);
            col.addView(clock);
        } else if (style.equals("analogue")) {
            face = new ClockFace(this);
            ((ClockFace) face).ink = ink;
            int fs = Math.round(Ui.dp(120) * k);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(fs, fs);
            flp.bottomMargin = Ui.dp(4);
            col.addView(face, flp);
        } else if (style.equals("words")) {
            words = new TextView(this);
            Ui.text(words, 34 * k, 250, ink);
            words.setMaxWidth(Ui.dp(380));
            words.setLineSpacing(0, 1.05f);
            if (Ui.textShadow) words.setShadowLayer(Ui.dp(10), 0, Ui.dp(2), 0x66000000);
            col.addView(words);
            updateClockStyles();
        }
        // "Saturday 12 December · Good evening" on one line under the clock.
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(Ui.dp(4), 0, 0, 0);
        TextClock date = new TextClock(this);
        String df = Prefs.get(this, Prefs.DATE);
        String dfmt = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),
                df.equals("short") ? "EEEdMMM" : df.equals("numeric") ? "ddMM" : "EEEEdMMMM");
        date.setFormat12Hour(dfmt);
        date.setFormat24Hour(dfmt);
        Ui.text(date, 13, 400, 0xCCFFFFFF);
        if (Ui.textShadow) date.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x99000000);
        boolean showDate = !Prefs.is(this, Prefs.DATE, "off");
        if (showDate) line.addView(date);
        greeting = new TextView(this);
        Ui.text(greeting, 13, 400, 0xCCFFFFFF);
        if (Ui.textShadow) greeting.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x99000000);
        greetSep = showDate ? " \u00B7 " : "";
        if (Prefs.is(this, Prefs.GREETING, "on")) line.addView(greeting);
        if (line.getChildCount() > 0) {
            // The big clock's font leaves room below the digits; pull the date up into it.
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            if (style.equals("large") || style.equals("outline") || style.equals("bold")) llp.topMargin = -Math.round(Ui.dp(12) * k);
            col.addView(line, llp);
        }
        updateGreeting();
        // Rendered once into a GPU layer: the soft text shadows are not redrawn every frame.
        col.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        return col;
    }

    private View dockBlock() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        // Tile bottoms sit 3.4 % of the screen width above the bottom edge, as in the mockup.
        col.setPadding(0, 0, 0, Ui.dp(14.6f));

        // The selected app's name and what OK does, well above the dock.
        focusTitle = new TextView(this);
        Ui.text(focusTitle, 15, 500, Ui.INK);
        focusTitle.setSingleLine(true);
        focusTitle.setEllipsize(TextUtils.TruncateAt.END);
        focusTitle.setPadding(Ui.dp(Ui.CONTENT_X), 0, Ui.dp(48), 0);
        if (Ui.textShadow) focusTitle.setShadowLayer(Ui.dp(8), 0, Ui.dp(1), 0x80000000);
        focusTitle.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        col.addView(focusTitle);
        focusHint = new TextView(this);
        Ui.text(focusHint, 10, 400, 0xAAFFFFFF);
        focusHint.setPadding(Ui.dp(Ui.CONTENT_X), Ui.dp(2), Ui.dp(48), Ui.dp(48.8f));
        if (Ui.textShadow) focusHint.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x80000000);
        col.addView(focusHint);
        TextView fav = new TextView(this);
        favLabel = fav;
        fav.setText("Favourites");
        Ui.text(fav, 10, 400, 0xBBFFFFFF);
        fav.setPadding(Ui.dp(Ui.CONTENT_X + 2), 0, 0, Ui.dp(1));
        if (Ui.textShadow) fav.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0x80000000);
        col.addView(fav);

        dockScroll = new Glide.Horizontal(this);
        dockScroll.followFocus = false;   // onTileFocus places it, so the glow knows where the tile lands
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        dockScroll.setClipChildren(false);
        // Tiles scrolling left disappear at the menu edge instead of sliding under it.
        dockScroll.setPadding(Ui.dp(Ui.CONTENT_X - 12), 0, 0, 0);   // tile edges line up with the clock
        dockScroll.setClipToPadding(true);
        dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);
        dock.setPadding(Ui.dp(4), Ui.dp(12), Ui.dp(40), Ui.dp(10));
        dockScroll.addView(dock);
        col.addView(dockScroll, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    // ---------------------------------------------------------------- data

    @Override
    public void onApps(List<Apps.App> list) {
        if (safe) {
            fillSafeList(list);
            return;
        }
        appsPage.setApps(visibleApps(list));
        inputsPage.setInputs(apps.inputs());
        refreshRecents();
        rebuildDock();
    }

    private void refreshRecents() {
        if (appsPage != null) appsPage.setRecents(Prefs.kidsNow(this) ? new ArrayList<>() : apps.recents(AppsPage.COLS));
    }

    private void rebuildDock() {
        if (moving != null) return;
        View f = getCurrentFocus();
        boolean dockHadFocus = f != null && f.getParent() == dock;
        String keep = focusedPkg;
        dock.removeAllViews();
        int size = Ui.dp(TILE_DP) + Ui.dp(16);
        boolean names = Prefs.is(this, Prefs.DOCK_NAMES, "on");
        boolean kids = Prefs.kidsNow(this);
        for (String pkg : apps.favourites()) {
            final Apps.App a = apps.find(pkg);
            if (a == null) continue;
            TileView t = new TileView(this, a, 0, TILE_DP);
            if (names) t.showName(true);
            t.setOnClickListener(v -> launch(a, v));
            t.setOnLongClickListener(v -> {
                showOptions(a, v);
                return true;
            });
            t.setOnFocusChangeListener((v, has) -> { if (has) onTileFocus((TileView) v); });
            dock.addView(t, new LinearLayout.LayoutParams(size, size + (names ? TileView.labelHeight() : 0)));
        }
        TileView plus = new TileView(this, null, TileView.PLUS, TILE_DP);
        plus.setOnClickListener(v -> openPage(appsPage, TopBar.APPS));
        plus.setOnFocusChangeListener((v, has) -> { if (has) onTileFocus((TileView) v); });
        if (names) plus.showName(true);
        dock.addView(plus, new LinearLayout.LayoutParams(size, size + (names ? TileView.labelHeight() : 0)));
        if (kids) plus.setVisibility(View.GONE);
        View target = null;
        for (int i = 0; i < dock.getChildCount(); i++) {
            TileView t = (TileView) dock.getChildAt(i);
            if (t.app != null && t.app.pkg.equals(keep)) target = t;
        }
        if (target == null) target = dock.getChildAt(0);
        if (firstDock) {
            // Entrance: tiles rise into place one after another.
            for (int i = 0; i < dock.getChildCount(); i++) {
                View t = dock.getChildAt(i);
                t.setAlpha(0f);
                t.setTranslationY(Ui.dp(28));
                t.animate().alpha(1f).translationY(0).setStartDelay(220 + i * 45L).setDuration(560).setInterpolator(Page.EASE).start();
            }
        }
        if ((dockHadFocus || f == null || firstDock) && !anyPageOpen()) {
            firstDock = false;
            final View tv = target;
            dock.postDelayed(tv::requestFocus, 0);
        }
    }

    private void onTileFocus(final TileView t) {
        if (moving == null) t.tilt(lastDir);
        lastDir = 0;
        focusedPkg = t.app != null ? t.app.pkg : null;
        String title = t.app != null ? t.app.label : "Add apps";
        focusHint.setText(t.app != null ? "OK to open \u00B7 hold OK for options" : "OK to choose apps for the dock");
        if (!title.contentEquals(focusTitle.getText())) {
            focusTitle.setText(title);
            focusTitle.setAlpha(0f);
            focusTitle.setTranslationX(Ui.dp(lastDirSign() * 8));
            focusTitle.animate().alpha(1f).translationX(0).setDuration(260).setInterpolator(Page.EASE).start();
        }
        // Keep the selected tile well inside the screen.
        // Worked out against where the dock is heading, not where it is mid-glide, so quick
        // presses keep adding up smoothly.
        int[] loc = new int[2];
        t.getLocationInWindow(loc);
        int from = dockScroll.glide.target();
        int x = loc[0] - (from - dockScroll.getScrollX());
        int w = root.getWidth();
        int margin = Ui.dp(Ui.CONTENT_X + 20);
        int dx = 0;
        if (x < margin) dx = x - margin;
        else if (x + t.getWidth() > w - Ui.dp(80)) dx = x + t.getWidth() - (w - Ui.dp(80));
        int to = dx != 0 ? dockScroll.glide.to(from + dx) : from;
        float cx = x - (to - from) + t.getWidth() / 2f;
        glow.moveTo(cx, t.app != null ? t.app.color : 0xFF8899BB);
    }

    private int dirSeen;

    private int lastDirSign() { return dirSeen; }

    private void onWallpaper(Bitmap blur, Photos.Photo p) {
        GlassView.setSource(blur, wallpaper.sharp());
    }

    private String greetSep = "";

    private void updateGreeting() {
        if (greeting == null) return;
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String g = h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night";
        Prefs.Profile p = Prefs.current(this);
        if (Prefs.profiles(this).size() > 1) g += ", " + p.name;
        long left = Prefs.leftMs(this, p);
        if (left >= 0) g += "  ·  " + Prefs.leftText(left);
        greeting.setText(greetSep + g);
    }

    // ---------------------------------------------------------------- pages and menu

    private boolean anyPageOpen() {
        for (Page p : pages) if (p.open) return true;
        return false;
    }

    private Page openPage() {
        for (Page p : pages) if (p.open) return p;
        return null;
    }

    private void openPage(Page p, int item) {
        for (Page other : pages) if (other != p && other.open) other.hide();
        options.hide(false);
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        glow.clear();
        menu.setCurrent(item);
        menu.setShown(p != customisePage);
        p.show();
        // The gallery fills the screen with its own pictures: rest the video wallpaper meanwhile.
        if (p == galleryPage) {
            wallpaper.stop();
            // Speed: once the gallery's own picture covers the screen, stop drawing the wallpaper.
            // (Not with a live wallpaper: hiding it would take away the video's surface.)
            ui.postDelayed(() -> { if (galleryPage.open && !wallpaper.hasVideo()) wallpaper.setVisibility(View.INVISIBLE); }, 320);
        }
        ui.removeCallbacks(hideHome);
        if (p == customisePage) {
            home.setVisibility(View.VISIBLE);
            preview(true);
            return;
        }
        preview(false);
        // Once the page's glass covers it, stop drawing the home screen underneath.
        ui.postDelayed(hideHome, 320);
    }

    /** Shrink Home into Customise's preview frame, or put it back full screen. */
    private void preview(boolean on) {
        if (on == (stage.getScaleX() < 1f) && (on || backdrop.getVisibility() == View.GONE)) return;
        float s = CustomisePage.PREVIEW_W / 960f;
        stage.setPivotX(0);
        stage.setPivotY(0);
        if (on) {
            backdrop.setVisibility(View.VISIBLE);
            stage.setClipToOutline(true);
            stage.animate().scaleX(s).scaleY(s)
                    .translationX(Ui.dp(CustomisePage.PREVIEW_X)).translationY(Ui.dp(CustomisePage.PREVIEW_Y))
                    .setDuration(Ui.reduceMotion ? 0 : 420).setInterpolator(Page.EASE).withLayer().withEndAction(() ->
                            // Speed: keep the shrunken Home as a cached picture while Customise is
                            // open; it is redrawn only when something in Home changes, not on
                            // every move in the settings list.
                            stage.post(() -> { if (stage.getScaleX() < 1f) stage.setLayerType(View.LAYER_TYPE_HARDWARE, null); })).start();
        } else {
            stage.setLayerType(View.LAYER_TYPE_NONE, null);
            stage.animate().scaleX(1f).scaleY(1f).translationX(0).translationY(0)
                    .setDuration(Ui.reduceMotion ? 0 : 360).setInterpolator(Page.EASE).withLayer().withEndAction(() -> {
                        if (stage.getScaleX() < 1f) return;
                        stage.setClipToOutline(false);
                        backdrop.setVisibility(View.GONE);
                    }).start();
        }
    }

    private final Runnable hideHome = () -> { if (anyPageOpen()) home.setVisibility(View.INVISIBLE); };

    private void goHome(boolean firstTile) {
        for (Page p : pages) if (p.open) p.hide();
        menu.setCurrent(TopBar.HOME);
        focusDock(firstTile);
    }

    @Override
    public void onPageClosed(Page p) {
        if (p == customisePage) preview(false);
        if (p == galleryPage) {
            wallpaper.setVisibility(View.VISIBLE);
            if (resumed) wallpaper.start();
        }
        if (anyPageOpen()) return;
        menu.setShown(true);
        menu.setCurrent(TopBar.HOME);
        home.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        ui.removeCallbacks(hideHome);
        home.setVisibility(View.VISIBLE);
        if (!menu.hasFocus()) focusDock(false);
    }

    @Override
    public void onPageExitLeft() {
        // Left at a page's first column stays put; the bar is reached with Up.
    }

    @Override
    public View barTarget() { return menu.currentButton(); }

    @Override
    public void onAvatar() {
        for (Page pg : pages) if (pg.open) pg.hide();
        showWho();
    }

    /** The person at the top right of the bar. */
    private void applyPerson() {
        if (menu == null) return;
        Prefs.Profile p = Prefs.current(this);
        int col = p.color != 0 ? p.color : 0xFFE86A8A;
        menu.setPerson(p.name, blend(col, 0xFFFFFFFF, 0.35f), col);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    @Override
    public void onMenuSelect(int item) {
        if (item != TopBar.HOME && item != TopBar.SETTINGS) menu.pageOpening();
        Sounds.pop();
        switch (item) {
            case TopBar.SEARCH:
                if (!appsPage.open) openPage(appsPage, TopBar.SEARCH);
                menu.setCurrent(TopBar.SEARCH);
                appsPage.showSearch();
                break;
            case TopBar.HOME:
                goHome(true);
                break;
            case TopBar.APPS:
                openPage(appsPage, TopBar.APPS);
                break;
            case TopBar.INPUTS:
                openPage(inputsPage, TopBar.INPUTS);
                break;
            case TopBar.ART:
                openArt(false);
                break;
            case TopBar.WIDGETS:
                openPage(widgetsPage, TopBar.WIDGETS);
                break;
            case TopBar.PHONE:
                openPage(phonePage, TopBar.PHONE);
                break;
            case TopBar.SETTINGS:
                if (Prefs.kidsNow(this)) {
                    PinPad.guard(pinPad, this, "Parent PIN to change settings", () -> {
                        menu.pageOpening();
                        openPage(customisePage, TopBar.SETTINGS);
                    });
                } else {
                    menu.pageOpening();
                    openPage(customisePage, TopBar.SETTINGS);
                }
                break;
        }
    }

    @Override
    public void onMenuExitRight() {
        if (openPage() == null && widgetCol.getChildCount() > 0 && widgetCol.getVisibility() == View.VISIBLE) {
            widgetCol.getChildAt(0).requestFocus();
        } else {
            onMenuExit();
        }
    }

    @Override
    public void onMenuExit() {
        Page p = openPage();
        if (p != null) {
            View f = p.firstFocus();
            if (f != null) f.requestFocus();
        } else {
            focusDock(false);
        }
    }

    // ---------------------------------------------------------------- actions

    /** The gallery was opened from Apps: Back returns there instead of to Home. */
    private boolean galleryFromApps;

    @Override
    public void launch(final Apps.App a, View from) {
        if (Apps.WALLPAPERS.equals(a.pkg)) {   // built in: opens the gallery inside Home
            Sounds.pop();
            Runnable open = () -> {
                galleryFromApps = appsPage.open;
                openPage(galleryPage, TopBar.APPS);
            };
            if (from instanceof TileView) ((TileView) from).launchPulse(open);
            else open.run();
            return;
        }
        Runnable go = () -> {
            try {
                startActivity(a.launch);
            } catch (Exception e) {
                Intent alt = a.isInput ? getPackageManager().getLeanbackLaunchIntentForPackage(Inputs.PLAYER)
                        : getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg);
                if (alt == null && !a.isInput) alt = getPackageManager().getLaunchIntentForPackage(a.pkg);
                try {
                    if (alt == null) throw e;
                    startActivity(alt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e2) {
                    say(a.label + " couldn't be opened");
                }
            }
        };
        Sounds.pop();
        if (from instanceof TileView) ((TileView) from).launchPulse(go);
        else go.run();
    }

    @Override
    public void showOptions(final Apps.App a, final View from) {
        if (a == null || Prefs.kidsNow(this)) return;
        List<OptionsMenu.Item> items = new ArrayList<>();
        boolean inDock = from.getParent() == dock;
        final boolean fav = apps.isFav(a.pkg);
        if (inDock) items.add(new OptionsMenu.Item("Move", () -> startMove((TileView) from)));
        items.add(new OptionsMenu.Item(fav ? "Remove from Home" : "Add to Home", () -> {
            toggleFavourite(a);
            if (!inDock) from.requestFocus();
        }));
        if (!a.isInput && !Apps.WALLPAPERS.equals(a.pkg)) {
            items.add(new OptionsMenu.Item("App info", () -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    say("App info isn't available");
                }
            }));
        }
        options.show(from, a.label, items);
    }

    void toggleFavourite(Apps.App a) {
        boolean added = apps.toggleFav(a.pkg);
        say(added ? a.label + " added to Home" : a.label + " removed from Home");
        if (!safe) rebuildDock();
    }

    // ---- move mode: Left/Right moves the tile, OK or Back finishes

    private void startMove(TileView t) {
        moving = t;
        t.requestFocus();
        t.setMoving(true);
        say("Use ◀ ▶ to move  ·  OK when done");
    }

    private void endMove() {
        if (moving == null) return;
        moving.setMoving(false);
        TileView t = moving;
        moving = null;
        t.requestFocus();
    }

    private void moveBy(int delta) {
        int i = dock.indexOfChild(moving);
        int j = i + delta;
        // The "+" tile stays last.
        if (j < 0 || j >= dock.getChildCount() - 1) return;
        View neighbour = dock.getChildAt(j);
        float step = moving.getWidth();
        dock.removeViewAt(j);
        dock.addView(neighbour, i);
        apps.moveFav(moving.app.pkg, delta);
        // Slide both tiles from where they were to where they now are.
        neighbour.setTranslationX(-delta * step);
        neighbour.animate().translationX(0).setDuration(260).setInterpolator(Page.EASE).start();
        moving.setTranslationX(delta * step);
        moving.animate().translationX(0).setDuration(260).setInterpolator(Page.EASE).start();
        final TileView moved = moving;
        moved.post(() -> { if (moved.isAttachedToWindow()) onTileFocus(moved); });
    }

    private void openSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            say("Settings couldn't be opened");
        }
    }

    private void focusDock(boolean first) {
        if (dock == null || dock.getChildCount() == 0) return;
        View target = null;
        if (!first && focusedPkg != null) {
            for (int i = 0; i < dock.getChildCount(); i++) {
                TileView t = (TileView) dock.getChildAt(i);
                if (t.app != null && focusedPkg.equals(t.app.pkg)) target = t;
            }
        }
        if (target == null) {
            target = dock.getChildAt(0);
            dockScroll.glide.to(0);
        }
        target.requestFocus();
    }

    @Override
    public void say(String msg) {
        if (toast != null) toast.show(msg);
        else android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (safe) return super.dispatchKeyEvent(e);
        int c = e.getKeyCode();
        if (pinPad != null && pinPad.isShowing()) return pinPad.dispatchKeyEvent(e);
        if (TvService.instance == null && TvService.isPanelKey(c)) {
            // Helper switched off: the settings key still opens Customise from Home.
            if (e.getAction() == KeyEvent.ACTION_UP) onMenuSelect(TopBar.SETTINGS);
            return true;
        }
        if (moving != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (c == KeyEvent.KEYCODE_DPAD_LEFT) moveBy(-1);
                else if (c == KeyEvent.KEYCODE_DPAD_RIGHT) moveBy(1);
                else if (c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER
                        || c == KeyEvent.KEYCODE_BACK || c == KeyEvent.KEYCODE_ESCAPE) endMove();
            }
            return true;   // nothing else moves while a tile is being moved
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (c == KeyEvent.KEYCODE_DPAD_LEFT) { lastDir = -1; dirSeen = -1; }
            else if (c == KeyEvent.KEYCODE_DPAD_RIGHT) { lastDir = 1; dirSeen = 1; }
            else lastDir = 0;
            View f = getCurrentFocus();
            if (c == KeyEvent.KEYCODE_DPAD_LEFT && f != null && f.getParent() == dock && dock.indexOfChild(f) == 0) {
                return true;
            }
            // Up from the dock goes to the top bar; the widgets are reached with Right from the
            // last tile, or Down from the profile picture.
            if (c == KeyEvent.KEYCODE_DPAD_UP && f != null && f.getParent() == dock) {
                menu.enter();
                return true;
            }
            if (c == KeyEvent.KEYCODE_DPAD_RIGHT && f != null && f.getParent() == dock
                    && dock.indexOfChild(f) == dock.getChildCount() - 1 && widgetCol.getChildCount() > 0) {
                widgetCol.getChildAt(widgetCol.getChildCount() - 1).requestFocus();
                return true;
            }
            if (f instanceof Widget && f.getParent() == widgetCol && ((Widget) f).onKey(c)) {
                Sounds.tick();
                return true;
            }
            if (f != null && f.getParent() == widgetCol) {
                int i = widgetCol.indexOfChild(f);
                if (c == KeyEvent.KEYCODE_DPAD_DOWN && i == widgetCol.getChildCount() - 1) { focusDock(false); return true; }
                if (c == KeyEvent.KEYCODE_DPAD_UP && i == 0) { menu.enter(); return true; }
                if (c == KeyEvent.KEYCODE_DPAD_LEFT) { focusDock(false); return true; }
                if (c == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
                if (c == KeyEvent.KEYCODE_MENU && f instanceof Widget && !options.isShowing()) { widgetOptions((Widget) f); return true; }
            }
            if (c == KeyEvent.KEYCODE_MENU && f instanceof TileView && ((TileView) f).app != null && !options.isShowing()) {
                showOptions(((TileView) f).app, f);
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onBackPressed() {
        if (safe) return;
        if (options.isShowing()) { options.hide(true); return; }
        if (who.isShowing()) { who.back(); return; }
        if (profilesPage.open && profilesPage.back()) return;
        if (customisePage.open && customisePage.back()) return;
        if (menu.isOpen()) { onMenuExit(); return; }
        if (appsPage.open) {
            if (!appsPage.back()) appsPage.hide();
            return;
        }
        if (galleryPage.open && galleryFromApps) {
            galleryFromApps = false;
            openPage(appsPage, TopBar.APPS);
            return;
        }
        Page p = openPage();
        if (p != null) { p.hide(); return; }
        focusDock(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.hasExtra("perf")) {
            applyDebug(intent);
            recreate();
            return;
        }
        if (safe) return;
        if (intent != null && intent.hasExtra("fake_media")) {
            fakeMedia(intent.getBooleanExtra("fake_media", false));
            return;
        }
        if (intent != null && intent.hasExtra("widgets")) {
            // Test switch: am start -n com.custom.home/.HomeActivity --es widgets weather,air,status
            Widgets.setChosen(this, java.util.Arrays.asList(intent.getStringExtra("widgets").split(",")));
            rebuildWidgets();
            return;
        }
        if (handleOpenExtra(intent)) return;
        // Home pressed twice quickly: jump back to the app used last.
        long now = System.currentTimeMillis();
        boolean twice = now - lastHomeIntent < 600;
        lastHomeIntent = now;
        if (twice) {
            List<Apps.App> r = apps.recents(1);
            if (!r.isEmpty()) {
                launch(r.get(0), null);
                return;
            }
        }
        options.hide(false);
        endMove();
        goHome(true);
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        final android.content.Context app = getApplicationContext();
        Store.BG.execute(() -> TvService.ensureEnabled(app));
        VideoWall.prefetchAll(app);
        inFront = true;
        if (!safe) {
            menu.refreshStatus();
            wallpaper.start();
            ui.removeCallbacks(minute);
            minute.run();
            ui.postDelayed(healthy, 60_000);
            ui.post(this::refreshRecents);
            for (Widget w : widgets) w.show();
            if (Store.prefs(this).getBoolean("ask_who", false)) {
                Store.prefs(this).edit().putBoolean("ask_who", false).apply();
                if (Prefs.profiles(this).size() > 1 && !who.isShowing()) showWho();
            }
            if (customisePage.open) customisePage.paint();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        inFront = false;
        ui.removeCallbacks(minute);
        ui.removeCallbacks(healthy);
        if (wallpaper != null) wallpaper.stop();
        for (Widget w : widgets) w.hide();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && wallpaper != null && !resumed) wallpaper.release();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(packages); } catch (Exception ignored) { }
        ui.removeCallbacksAndMessages(null);
        if (wallpaper != null) wallpaper.shutdown();
        apps.shutdown();
        Store.unlisten(this);
        for (Widget w : widgets) w.hide();
        if (!safe) PhoneServer.stop();
        Sounds.release();
        if (fake != null) fake.release();
    }

    // ---------------------------------------------------------------- widgets

    private void rebuildWidgets() {
        if (widgetCol == null) return;
        Widget.applySize(this);   // the size setting belongs to the person watching
        ViewGroup.LayoutParams wl = widgetCol.getLayoutParams();
        if (wl != null && wl.width != Ui.dp(Widget.WIDTH_DP)) { wl.width = Ui.dp(Widget.WIDTH_DP); widgetCol.setLayoutParams(wl); }
        View f = getCurrentFocus();
        String keepKind = f instanceof Widget ? ((Widget) f).kind : null;
        boolean hadFocus = f != null && f.getParent() == widgetCol;
        for (Widget w : widgets) w.hide();
        widgets.clear();
        widgetCol.removeAllViews();
        List<String> kinds = Widgets.chosen(this);
        View target = null;
        for (String k : kinds) {
            Widget w = Widgets.create(this, k, this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, w.cardHeight());
            if (widgetCol.getChildCount() > 0) lp.topMargin = Ui.dp(10.6f);
            widgetCol.addView(w, lp);
            widgets.add(w);
            if (k.equals(keepKind)) target = w;
            if (resumed) w.show(); else w.refresh();
        }
        // No "Add widget" card on Home: widgets are added from Customise › Widgets.
        for (int i = 0; i < widgetCol.getChildCount(); i++) {
            View v = widgetCol.getChildAt(i);
            v.setOnFocusChangeListener(chain(v.getOnFocusChangeListener(), (vv, has) -> { if (has) onWidgetFocus(vv); }));
            if (firstWidgets) {
                // Entrance: cards slide in from the right, one after another.
                v.setAlpha(0f);
                v.setTranslationX(Ui.dp(24));
                v.animate().alpha(1f).translationX(0).setStartDelay(300 + i * 70L).setDuration(640).setInterpolator(Page.EASE).start();
            }
        }
        firstWidgets = false;
        if (hadFocus) {
            if (target == null && widgetCol.getChildCount() > 0) target = widgetCol.getChildAt(0);
            if (target != null) target.requestFocus();
        }
    }

    private static View.OnFocusChangeListener chain(final View.OnFocusChangeListener a, final View.OnFocusChangeListener b) {
        return (v, has) -> {
            if (a != null) a.onFocusChange(v, has);
            b.onFocusChange(v, has);
        };
    }

    private void onWidgetFocus(View v) {
        glow.clear();
        String t = v instanceof Widget ? Widgets.title(((Widget) v).kind) : "Widgets";
        focusHint.setText(v instanceof Widget ? ((Widget) v).hint() : "OK to choose widgets");
        if (!t.contentEquals(focusTitle.getText())) {
            focusTitle.setText(t);
            focusTitle.setAlpha(0f);
            focusTitle.animate().alpha(1f).setDuration(260).setInterpolator(Page.EASE).start();
        }
        focusedPkg = null;
    }

    @Override
    public void onWidgetsChanged() {
        rebuildWidgets();
    }

    @Override
    public void openPhonePage() {
        menu.pageOpening();
        openPage(phonePage, TopBar.PHONE);
    }

    @Override
    public void launchPackage(String pkg) {
        Apps.App a = apps.find(pkg);
        if (a != null) { launch(a, null); return; }
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        try {
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            say("That app couldn't be opened");
        }
    }

    @Override
    public void widgetOptions(final Widget w) {
        List<OptionsMenu.Item> items = new ArrayList<>(w.options());
        final List<String> kinds = new ArrayList<>(Widgets.chosen(this));
        final int i = kinds.indexOf(w.kind);
        if (i > 0) items.add(new OptionsMenu.Item("Move up", () -> moveWidget(w.kind, -1)));
        if (i >= 0 && i < kinds.size() - 1) items.add(new OptionsMenu.Item("Move down", () -> moveWidget(w.kind, 1)));
        items.add(new OptionsMenu.Item("Change widgets", () -> {
            widgetsPage.focusOn(w.kind);
            openPage(widgetsPage, TopBar.WIDGETS);
        }));
        items.add(new OptionsMenu.Item("Remove from Home", () -> {
            kinds.remove(w.kind);
            Widgets.setChosen(this, kinds);
            say(Widgets.title(w.kind) + " removed from Home");
            rebuildWidgets();
            if (widgetCol.getChildCount() > 0) widgetCol.getChildAt(0).requestFocus();
            else focusDock(false);
        }));
        options.show(w, Widgets.title(w.kind), items);
    }

    private void moveWidget(String kind, int delta) {
        List<String> kinds = new ArrayList<>(Widgets.chosen(this));
        int i = kinds.indexOf(kind), j = i + delta;
        if (i < 0 || j < 0 || j >= kinds.size()) return;
        Collections.swap(kinds, i, j);
        Widgets.setChosen(this, kinds);
        Widget moved = widgets.get(i), other = widgets.get(j);
        float dy = moved.getHeight() + Ui.dp(10), dyOther = other.getHeight() + Ui.dp(10);
        rebuildWidgets();
        // Slide the two cards past each other into their new places.
        Widget a = widgets.get(j), b = widgets.get(i);
        a.setTranslationY(-delta * dyOther);
        b.setTranslationY(delta * dy);
        a.animate().translationY(0).setDuration(320).setInterpolator(Page.EASE).start();
        b.animate().translationY(0).setDuration(320).setInterpolator(Page.EASE).start();
        a.requestFocus();
    }

    @Override
    public void onStoreChanged(String what) {
        if (what.startsWith("pref:")) { onPref(what.substring(5)); return; }
        if (what.equals("profile")) { applyProfile(); return; }
        if (what.equals("profiles")) { updateGreeting(); return; }
        if (what.equals("kids_blocked")) {
            String pkg = Store.prefs(this).getString("kids_blocked", "");
            Apps.App a = apps.find(pkg);
            say((a != null ? a.label : "That app") + " isn't one of " + Prefs.current(this).name + "'s apps");
            return;
        }
        if (what.equals("photos") && wallpaper != null) wallpaper.photosChanged();
        for (Widget w : widgets) w.guard(() -> w.onStoreChanged(what));
        if (what.equals("note")) {
            List<Store.Note> n = Store.notes(this);
            if (!n.isEmpty() && n.get(0).at > lastNoteSeen) {
                Store.Note note = n.get(0);
                if (System.currentTimeMillis() - note.at < 15_000) {
                    say((note.from.isEmpty() ? "New note" : "New note from " + note.from) + ": " + shorten(note.text, 48));
                }
            }
            lastNoteSeen = n.isEmpty() ? 0 : n.get(0).at;
        }
        if (what.equals("photos") && !widgets.isEmpty()) {
            boolean frame = false;
            for (Widget w : widgets) frame |= w.kind.equals("photos");
            if (!frame) say("Photos received. Add the Photo frame widget to see them.");
        }
        if (phonePage != null && phonePage.open) phonePage.build();
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1).trim() + "…";
    }

    // ---- test switch: a pretend media app, to check the Now playing widget without sound

    private android.media.session.MediaSession fake;

    private void fakeMedia(boolean on) {
        if (fake != null) { fake.release(); fake = null; }
        if (!on) return;
        fake = new android.media.session.MediaSession(this, "test");
        Bitmap art = null;
        try {
            art = android.graphics.BitmapFactory.decodeStream(getAssets().open("wallpapers/1015.jpg"));
            art = Bitmap.createScaledBitmap(art, 400, 400, true);
        } catch (Exception ignored) { }
        fake.setMetadata(new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "Midnight Drive")
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Test artist")
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 200_000)
                .putBitmap(android.media.MediaMetadata.METADATA_KEY_ART, art).build());
        final android.media.session.MediaSession s = fake;
        final long[] pos = {64_000};
        final Runnable state = () -> { };
        android.media.session.MediaSession.Callback cb = new android.media.session.MediaSession.Callback() {
            boolean playing = true;
            void push() {
                s.setPlaybackState(new android.media.session.PlaybackState.Builder()
                        .setActions(android.media.session.PlaybackState.ACTION_PLAY_PAUSE | android.media.session.PlaybackState.ACTION_PLAY
                                | android.media.session.PlaybackState.ACTION_PAUSE)
                        .setState(playing ? android.media.session.PlaybackState.STATE_PLAYING : android.media.session.PlaybackState.STATE_PAUSED,
                                pos[0], playing ? 1f : 0f).build());
            }
            @Override public void onPlay() { playing = true; push(); }
            @Override public void onPause() { playing = false; push(); }
        };
        fake.setCallback(cb);
        cb.onPlay();
        fake.setActive(true);
    }

    // ---------------------------------------------------------------- customisation

    private void applyWallpaperPrefs() {
        long every = 120_000;
        try { every = Long.parseLong(Prefs.get(this, Prefs.WP_EVERY)) * 1000L; } catch (Exception ignored) { }
        wallpaper.configure(Prefs.get(this, Prefs.WP_SET), every, Prefs.is(this, Prefs.WP_MOTION, "zoom"), Prefs.pinnedPhoto(this));
        wallpaper.status = this::say;
        wallpaper.setVideo(Prefs.get(this, Prefs.WP_VIDEO));
    }

    /** The app name and hint above the dock, and the "Favourites" label: shown, name only or hidden. */
    private void applyHomeText() {
        if (focusTitle == null) return;
        String m = Prefs.get(this, Prefs.FOCUS_TEXT);
        // INVISIBLE, not GONE: the dock keeps its place on the screen.
        focusTitle.setVisibility(m.equals("off") ? View.INVISIBLE : View.VISIBLE);
        focusHint.setVisibility(m.equals("full") ? View.VISIBLE : View.INVISIBLE);
        if (favLabel != null) favLabel.setVisibility(Prefs.is(this, Prefs.FAV_LABEL, "on") ? View.VISIBLE : View.INVISIBLE);
    }

    private void restyleClock() {
        if (clockBlock == null) return;
        int i = home.indexOfChild(clockBlock);
        ViewGroup.LayoutParams lp = clockBlock.getLayoutParams();
        home.removeView(clockBlock);
        clockBlock = clockBlock();
        home.addView(clockBlock, i, lp);
        if (!Ui.reduceMotion) {
            clockBlock.setAlpha(0f);
            clockBlock.setTranslationY(Ui.dp(8));
            clockBlock.animate().alpha(1f).translationY(0).setDuration(420).setInterpolator(Page.EASE).start();
        }
    }

    /** Text colour for the clock colour setting. */
    static int clockInk(String c) {
        switch (c) {
            case "warm": return 0xFFFFE3C4;
            case "ice":  return 0xFFD5E9FF;
            case "mint": return 0xFFCFF5E3;
            case "rose": return 0xFFFFD6DE;
            default:     return 0xFFFFFFFF;
        }
    }

    private void updateClockStyles() {
        Calendar now = Calendar.getInstance();
        if (words != null) words.setText(Widgets.ClockW.inWords(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE)));
        if (face != null) face.invalidate();
    }

    /** A clean analogue face for the "Analogue" clock style; redrawn once a minute. */
    private static final class ClockFace extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        int ink = 0xFFFFFFFF;
        ClockFace(Context c) { super(c); }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            Calendar now = Calendar.getInstance();
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f - Ui.dp(2);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0x2E000000);
            cv.drawCircle(cx, cy, r, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(1));
            p.setColor(0x40FFFFFF);
            cv.drawCircle(cx, cy, r, p);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            for (int i = 0; i < 60; i++) {
                boolean hour = i % 5 == 0;
                if (!hour && i % 1 != 0) continue;
                double a = Math.PI * 2 * i / 60;
                float o = r - Ui.dp(5), len = hour ? Ui.dp(7) : Ui.dp(2.5f);
                p.setStrokeWidth(hour ? Ui.dp(2) : Ui.dp(1));
                p.setColor(hour ? 0xD9FFFFFF : 0x59FFFFFF);
                cv.drawLine(cx + (float) Math.sin(a) * o, cy - (float) Math.cos(a) * o,
                        cx + (float) Math.sin(a) * (o - len), cy - (float) Math.cos(a) * (o - len), p);
            }
            double m = now.get(Calendar.MINUTE), hr = now.get(Calendar.HOUR) + m / 60.0;
            p.setColor(ink);
            p.setStrokeWidth(Ui.dp(4));
            double ah = Math.PI * 2 * hr / 12, am = Math.PI * 2 * m / 60;
            cv.drawLine(cx, cy, cx + (float) Math.sin(ah) * r * 0.5f, cy - (float) Math.cos(ah) * r * 0.5f, p);
            p.setStrokeWidth(Ui.dp(2.6f));
            cv.drawLine(cx, cy, cx + (float) Math.sin(am) * r * 0.76f, cy - (float) Math.cos(am) * r * 0.76f, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0xFFFFB86B);
            cv.drawCircle(cx, cy, Ui.dp(3.5f), p);
        }
    }

    /** A setting changed in Customise (or the quick panel): show it on Home now. */
    /**
     * The first time Home appears after the TV is switched on: a greeting on black, a soft
     * chime, then the photo fades up from black and the clock rises into place.
     */
    private void maybeIntro(boolean force) {
        long boot = (System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()) / 60_000;
        boolean fresh = android.os.SystemClock.elapsedRealtime() < 10 * 60_000
                && Store.prefs(this).getLong("intro_boot", -1) != boot;
        if (!force && !fresh) return;
        Store.prefs(this).edit().putLong("intro_boot", boot).apply();

        final FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(0xFF000000);
        cover.setClickable(true);
        final TextView hello = new TextView(this);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        hello.setText(h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night");
        Ui.text(hello, 30, 250, Ui.INK);
        hello.setLetterSpacing(0.01f);
        hello.setAlpha(0f);
        hello.setTranslationY(Ui.dp(10));
        cover.addView(hello, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        clockBlock.animate().cancel();
        clockBlock.setAlpha(0f);

        hello.animate().alpha(1f).translationY(0).setStartDelay(250).setDuration(700).setInterpolator(Page.EASE)
                .withStartAction(Sounds::chime).start();
        ui.postDelayed(() -> {
            hello.animate().alpha(0f).translationY(-Ui.dp(6)).setDuration(450).setInterpolator(Page.EASE).start();
            cover.animate().alpha(0f).setStartDelay(250).setDuration(1100).setInterpolator(Page.EASE).withEndAction(() -> {
                root.removeView(cover);
            }).start();
            clockBlock.setTranslationY(Ui.dp(14));
            clockBlock.animate().alpha(1f).translationY(0).setStartDelay(800).setDuration(800).setInterpolator(Page.EASE).start();
        }, 1700);
    }

    /** Full-screen art mode; any button comes back here. */
    private void openArt(boolean night) {
        goHome(false);
        ui.postDelayed(() -> {
            startActivity(new Intent(this, ArtActivity.class).putExtra("night", night));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }, 120);
    }

    private void onPref(String key) {
        switch (key) {
            case "wp_set": case "wp_every": case "wp_motion": case "wp_video": case "wp_video_q": case "wp_photo":
                if (key.equals("wp_video_q")) VideoWall.prefetchAll(this);
                applyWallpaperPrefs();
                break;
            case "clock_style": case "clock_24": case "date": case "greeting": case "clock_size": case "clock_colour":
                restyleClock();
                break;
            case "dock_size":
                TILE_DP = Prefs.is(this, Prefs.DOCK_SIZE, "compact") ? 49.5f : 62f;
                rebuildDock();
                break;
            case "dock_names":
                rebuildDock();
                break;
            case "focus_text": case "fav_label":
                applyHomeText();
                break;
            case "widget_size":
                rebuildWidgets();
                break;
            case "widgets_on":
                widgetCol.setVisibility(Prefs.is(this, Prefs.WIDGETS_ON, "on") ? View.VISIBLE : View.GONE);
                break;
            case "glass":
                Prefs.applyGlobals(this);
                GlassView.refreshAll();
                Surface.refreshAll();
                Surface.invalidateTree(getWindow().getDecorView());   // views that paint the style themselves
                break;
            case "glow":
                Prefs.applyGlobals(this);
                glow.enabled = Ui.glow;
                glow.clear();
                break;
            case "motion":
                Prefs.applyGlobals(this);
                applyWallpaperPrefs();
                break;
            case "text":
                // Every page is laid out for the text size, so restart Home and come back here.
                reopenCustomise = customisePage.open;
                ui.postDelayed(this::recreate, 250);
                break;
            case "sounds":
                Sounds.configure(this);
                Sounds.stockClicks(this);
                Sounds.pop();
                break;
            case "art_saver":
                if (!ArtDream.apply(this)) say("The TV didn't allow changing its screensaver");
                else say(Prefs.is(this, Prefs.ART_SAVER, "on") ? "Art mode appears when the TV is left alone" : "The TV's own screensaver is back");
                break;
            case "eye": case "eye_warmth":
                if (TvService.instance == null) say("Eye comfort needs the Home helper, which is switched off");
                break;
        }
    }

    @Override
    public void choose(View row, String title, List<OptionsMenu.Item> items, int focus) {
        options.show(row, title, items, focus);
    }

    @Override
    public void customiseAction(String action) {
        switch (action) {
            case Prefs.ACTION_WIDGETS: openPage(widgetsPage, TopBar.WIDGETS); break;
            case Prefs.ACTION_PROFILES: openPage(profilesPage, TopBar.SETTINGS); break;
            case Prefs.ACTION_PHONE: openPage(phonePage, TopBar.PHONE); break;
            case Prefs.ACTION_GALLERY: galleryFromApps = false; openPage(galleryPage, TopBar.SETTINGS); break;
            case CustomisePage.ACTION_TV_SETTINGS: openSettings(); break;
        }
    }

    // ---------------------------------------------------------------- people

    private List<Apps.App> visibleApps(List<Apps.App> list) {
        Prefs.Profile p = Prefs.current(this);
        if (!p.kids) return list;
        List<Apps.App> out = new ArrayList<>();
        for (Apps.App a : list) if (p.allowed.contains(a.pkg)) out.add(a);
        return out;
    }

    /** Someone else is watching: their wallpaper, clock, apps and widgets. */
    private void applyProfile() {
        applyPerson();
        TILE_DP = Prefs.is(this, Prefs.DOCK_SIZE, "compact") ? 49.5f : 62f;
        applyWallpaperPrefs();
        restyleClock();
        rebuildDock();
        rebuildWidgets();
        widgetCol.setVisibility(Prefs.is(this, Prefs.WIDGETS_ON, "on") ? View.VISIBLE : View.GONE);
        appsPage.setApps(visibleApps(apps.all()));
        if (Prefs.kidsNow(this)) appsPage.setRecents(new ArrayList<>());
        else refreshRecents();
        updateGreeting();
    }

    /** Keep the remote's focus inside an overlay (Who's watching, a name box). */
    private void modal(boolean on) {
        home.setDescendantFocusability(on || anyPageOpen() ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        menu.setDescendantFocusability(on ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        for (Page p : pages) if (p.open) p.setDescendantFocusability(on ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    private void showWho() {
        options.hide(false);
        modal(true);
        who.setOnClosed(() -> modal(false));
        who.showWho(this::pickProfile, profilesPage);
    }

    private void pickProfile(final Prefs.Profile p) {
        Runnable go = () -> {
            boolean changed = !p.id.equals(Prefs.currentId(this));
            if (who.isShowing()) who.close();
            if (changed) {
                Prefs.setCurrent(this, p.id);
                say(p.kids ? "Hi " + p.name + "! " + Prefs.leftText(Prefs.leftMs(this, p)) : "Welcome back, " + p.name);
            }
            for (Page pg : pages) if (pg.open) pg.hide();
            ui.postDelayed(() -> focusDock(true), 60);
        };
        Prefs.Profile cur = Prefs.current(this);
        if (cur.kids && !p.kids && !p.id.equals(cur.id)) PinPad.guard(pinPad, this, "Parent PIN to switch to " + p.name, go);
        else go.run();
    }

    private boolean handleOpenExtra(Intent intent) {
        if (intent == null || !intent.hasExtra("open")) return false;
        String what = intent.getStringExtra("open");
        intent.removeExtra("open");
        ui.postDelayed(() -> {
            options.hide(false);
            if ("who".equals(what)) {
                for (Page pg : pages) if (pg.open) pg.hide();
                showWho();
            } else if ("inputs".equals(what) && !Prefs.kidsNow(this)) {
                menu.pageOpening();
                openPage(inputsPage, TopBar.INPUTS);
            } else if ("intro".equals(what)) {
                maybeIntro(true);
            } else if ("panel".equals(what)) {
                if (TvService.instance != null) TvService.instance.openPanel();
            } else if ("art".equals(what) || "art_night".equals(what)) {
                openArt("art_night".equals(what));
            } else if ("customise".equals(what)) {
                onMenuSelect(TopBar.SETTINGS);
            } else if ("gallery".equals(what)) {
                customiseAction(Prefs.ACTION_GALLERY);
            }
        }, 120);
        return true;
    }

    @Override
    public void profileOptions(final Prefs.Profile p, final View from) {
        List<OptionsMenu.Item> items = new ArrayList<>();
        boolean current = p.id.equals(Prefs.currentId(this));
        if (!current) items.add(new OptionsMenu.Item("Switch to " + p.name, () -> pickProfile(p)));
        items.add(new OptionsMenu.Item("Rename", () -> askName("Rename " + p.name, p.name, n -> {
            p.name = n;
            Prefs.update(this, p);
            profilesPage.build();
            updateGreeting();
            focusProfile(p.id);
        })));
        if (p.kids) {
            items.add(new OptionsMenu.Item("Choose apps", () -> profilesPage.chooseApps(p)));
            items.add(new OptionsMenu.Item("Daily time: " + ProfilesPage.limitLabel(p.limitMin), () -> {
                List<OptionsMenu.Item> times = new ArrayList<>();
                int focus = 0;
                for (int i = 0; i < ProfilesPage.LIMITS.length; i++) {
                    final int m = ProfilesPage.LIMITS[i];
                    if (m == p.limitMin) focus = i;
                    times.add(new OptionsMenu.Item((m == p.limitMin ? "✓  " : "     ") + ProfilesPage.limitLabel(m), () -> {
                        p.limitMin = m;
                        Prefs.update(this, p);
                        profilesPage.build();
                        updateGreeting();
                        focusProfile(p.id);
                    }));
                }
                options.show(from, "Daily time for " + p.name, times, focus);
            }));
            items.add(new OptionsMenu.Item("Change parent PIN", () -> PinPad.guard(pinPad, this, "Current parent PIN", () -> {
                Prefs.setPin(this, null);
                pinPad.post(() -> PinPad.guard(pinPad, this, "", () -> say("Parent PIN changed")));
            })));
        }
        if (!p.id.equals("me")) {
            items.add(new OptionsMenu.Item("Remove " + p.name, () -> {
                List<OptionsMenu.Item> sure = new ArrayList<>();
                sure.add(new OptionsMenu.Item("Keep " + p.name, () -> focusProfile(p.id)));
                sure.add(new OptionsMenu.Item("Remove, and their settings", () -> {
                    Prefs.delete(this, p.id);
                    profilesPage.build();
                    say(p.name + " removed");
                    View f = profilesPage.firstFocus();
                    if (f != null) f.requestFocus();
                }));
                options.show(from, "Remove " + p.name + "?", sure);
            }));
        }
        options.show(from, p.name, items);
    }

    private void focusProfile(String id) {
        List<Prefs.Profile> all = Prefs.profiles(this);
        View first = profilesPage.firstFocus();
        if (first == null) return;
        ViewGroup row = (ViewGroup) first.getParent();
        for (int i = 0; i < all.size() && i < row.getChildCount(); i++) {
            if (all.get(i).id.equals(id)) { row.getChildAt(i).requestFocus(); return; }
        }
        first.requestFocus();
    }

    private void askName(String heading, String start, WhoView.NameDone done) {
        options.hide(false);
        modal(true);
        who.setOnClosed(() -> modal(false));
        who.askName(heading, start, done);
    }

    @Override
    public void addProfile(final boolean kids) {
        askName(kids ? "Child's name" : "Their name", "", name -> {
            final Prefs.Profile p = Prefs.add(this, name, kids);
            profilesPage.build();
            if (!kids) {
                say(name + " added. Their Home starts like a fresh one.");
                focusProfile(p.id);
                return;
            }
            Runnable next = () -> {
                say("Pick the apps " + name + " can use");
                profilesPage.chooseApps(p);
            };
            if (Prefs.pin(this) == null) pinPad.post(() -> PinPad.guard(pinPad, this, "", next));
            else next.run();
        });
    }

    @Override
    public void kidsAppsDone() {
        if (Prefs.kidsNow(this)) applyProfile();
    }

    @Override
    public List<Apps.App> allApps() { return apps.all(); }

    // ---------------------------------------------------------------- safe mode

    private LinearLayout safeList;

    /** Plain screen shown after repeated crashes, so the TV is always usable. */
    private void buildSafeMode() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Ui.BASE);
        col.setPadding(Ui.dp(Ui.SAFE_X), Ui.dp(Ui.SAFE_Y), Ui.dp(Ui.SAFE_X), Ui.dp(Ui.SAFE_Y));
        TextView title = new TextView(this);
        title.setText("Home is in safe mode");
        Ui.text(title, 24, 600, Ui.INK);
        col.addView(title);
        TextView why = new TextView(this);
        why.setText("The home screen stopped twice in a row, so this simple version is shown instead. "
                + HomeApp.lastCrash(this));
        Ui.text(why, 13, 400, Ui.INK_MUTE);
        why.setPadding(0, Ui.dp(6), 0, Ui.dp(14));
        col.addView(why);
        TextView retry = safeButton("Try the normal home screen again", v -> {
            HomeApp.clearCrashes(this);
            recreate();
        });
        col.addView(retry);
        col.addView(safeButton("Settings", v -> openSettings()));
        ScrollView sv = new ScrollView(this);
        safeList = new LinearLayout(this);
        safeList.setOrientation(LinearLayout.VERTICAL);
        safeList.setPadding(0, Ui.dp(14), 0, 0);
        sv.addView(safeList);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(col);
        retry.requestFocus();
    }

    private TextView safeButton(String label, View.OnClickListener l) {
        final TextView b = new TextView(this);
        b.setText(label);
        Ui.text(b, 15, 500, Ui.INK);
        b.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setOnFocusChangeListener((v, has) -> b.setBackgroundColor(has ? 0x33FFFFFF : 0));
        return b;
    }

    private void fillSafeList(List<Apps.App> list) {
        if (safeList == null) return;
        safeList.removeAllViews();
        for (Apps.App a : list) safeList.addView(safeButton(a.label, v -> launch(a, v)));
    }
}
