package com.custom.home;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Art mode opened from the menu. The picture stays until a button is pressed: Right shows the
 * next photo, every other button goes back to Home.
 */
public class ArtActivity extends Activity {

    private ArtView art;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable letSleep = () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ArtView.forceNight = getIntent().getBooleanExtra("night", false);
        // Stays on like a picture frame, but after four hours the TV's own power saving takes over again.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        art = new ArtView(this);
        ui.postDelayed(letSleep, 4 * 3_600_000L);
        setContentView(art);
        art.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onResume() {
        super.onResume();
        art.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        art.stop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(letSleep);   // otherwise this closed screen stays in memory for hours
        art.release();
        super.onDestroy();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                art.next();
                return true;
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.onKeyDown(code, e);
            default:
                return true;   // handled on key up, so the press doesn't reach Home
        }
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.onKeyUp(code, e);
            default:
                finish();
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                return true;
        }
    }
}
