package io.github.bags156.messagecenter;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Android only tells an app which song is playing (in Spotify, YouTube Music, or any app) if the
 * app has notification access, which it grants to a service like this one. ⊕ → Song playing only
 * asks Android what's playing, when you tap it. Google Messages' notifications for new texts: one wakes a
 * resting connection (Rest), and once this app has the same text, Google's duplicate is cleared
 * (GoogleCopies compares its newest line in memory; nothing from it is kept).
 */
public final class NowPlayingAccess extends NotificationListenerService {
    /** While Android has this access connected (GoogleCopies clears Google Messages' duplicate through it). */
    static volatile NowPlayingAccess live;
    @Override public void onListenerConnected() { live = this; }
    @Override public void onListenerDisconnected() { if (live == this) live = null; }
    @Override public void onDestroy() { if (live == this) live = null; super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { Rest.posted(this, sbn); GoogleCopies.posted(this, sbn); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {}
}
