package com.custom.home;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;

/** Lets the sleep timer turn the TV off. Its only power is "turn the screen off now". */
public class Admin extends DeviceAdminReceiver {

    static boolean sleepNow(Context c) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isAdminActive(new ComponentName(c, Admin.class))) {
                dpm.lockNow();
                return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }
}
