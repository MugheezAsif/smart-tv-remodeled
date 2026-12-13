package com.custom.home;

import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.Socket;

/** The TV's own screen sharing: Apple AirPlay (com.amlogic.airplay) and Miracast (com.tcl.miracast). */
final class ScreenShare {
    private ScreenShare() {}

    /** null until checked. AirPlay is on when its receiver listens on port 7000. */
    static volatile Boolean airplayOn;
    private static volatile long checkedAt;
    private static volatile boolean checking;

    static void check(Context c, Runnable done) {
        if (checking || System.currentTimeMillis() - checkedAt < 5_000) return;
        checking = true;
        Store.BG.execute(() -> {
            boolean on;
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", 7000), 400);
                on = true;
            } catch (Exception e) {
                on = false;
            }
            final boolean changed = airplayOn == null || airplayOn != on;
            airplayOn = on;
            checkedAt = System.currentTimeMillis();
            checking = false;
            if (changed && done != null) Store.UI.post(done);
        });
    }

    /** The name the TV shows to phones and computers. */
    static String tvName(Context c) {
        String n = null;
        try { n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) { }
        return n == null || n.isEmpty() ? "this TV" : n;
    }

    static void openMiracast(Context c) {
        try {
            c.startActivity(new Intent().setClassName("com.tcl.miracast", "com.tcl.miracast.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            say(c, "Screen mirroring for Windows and Android isn't available on this TV");
        }
    }

    static void say(Context c, String msg) {
        Store.UI.post(() -> Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }
}
