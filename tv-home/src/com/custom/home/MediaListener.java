package com.custom.home;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Android lets the home screen see which app is playing music or video
 * (the "Now playing" widget). It reads no notifications.
 */
public class MediaListener extends NotificationListenerService {
}
