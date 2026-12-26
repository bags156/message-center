package io.github.bags156.messagecenter;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Android only tells an app which song is playing (in Spotify, YouTube Music, or any app) if the
 * app has notification access, which it grants to a service like this one. ⊕ → Song playing only
 * asks Android what's playing, when you tap it. The one use of notifications: that Google Messages
 * posted one for a new text, which wakes a resting connection (Rest). What they say isn't read.
 */
public final class NowPlayingAccess extends NotificationListenerService {
    @Override public void onNotificationPosted(StatusBarNotification sbn) { Rest.posted(this, sbn); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {}
}
