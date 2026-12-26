package io.github.bags156.messagecenter;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

/** The setting, the wake-up signal and the hourly check for resting while the screen's off (RestPlan). */
final class Rest {
    private Rest() {}
    static final String GOOGLE_MESSAGES = "com.google.android.apps.messaging";
    static final String CHECK = "io.github.bags156.messagecenter.REST_CHECK";
    private static final String KEY = "rest_screen_off", SEEN = "rest_notification_seen", PROVEN = "rest_proven";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }
    static boolean on(Context c) { return prefs(c).getBoolean(KEY, false); }
    static void set(Context c, boolean on) { prefs(c).edit().putBoolean(KEY, on).apply(); PairedService.restChanged(); }
    /** Google Messages' notifications have been seen, and none has been missed since. */
    static boolean proven(Context c) { return prefs(c).getBoolean(PROVEN, false); }
    static long lastSeen(Context c) { return prefs(c).getLong(SEEN, 0); }

    /** From notification access: a new text's notification wakes a resting connection. Its contents aren't read. */
    static void posted(Context c, StatusBarNotification n) {
        if (n == null || !GOOGLE_MESSAGES.equals(n.getPackageName()) || n.isOngoing()) return;
        Notification note = n.getNotification();
        if (note == null || !Notification.CATEGORY_MESSAGE.equals(note.category) && !note.extras.containsKey(Notification.EXTRA_MESSAGES)) return;
        prefs(c).edit().putLong(SEEN, System.currentTimeMillis()).putBoolean(PROVEN, true).apply();
        PairedService.wakeFromRest("Google Messages has a new text");
    }
    /** A text came with no notification: stay connected until Google Messages shows one again. */
    static void missed(Context c) {
        if (!proven(c)) return;
        prefs(c).edit().putBoolean(PROVEN, false).apply();
        Diagnostics.note("Rest: a text came without a Google Messages notification; staying connected until one is seen");
    }

    private static PendingIntent alarm(Context c) {
        return PendingIntent.getBroadcast(c, 4209, new Intent(c, PairedBootReceiver.class).setAction(CHECK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static void checkLater(Context c) {
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + RestPlan.CHECK_MS, alarm(c));
    }
    static void noCheck(Context c) { c.getSystemService(AlarmManager.class).cancel(alarm(c)); }

    /** One word or line for Settings. */
    static String state(Context c) {
        if (!NowPlaying.allowed(c)) return "Needs notification access. Tap to turn it on.";
        if (!proven(c)) return "Not resting yet: waiting to see a Google Messages notification for a new text. Tap to turn its notifications on. Silent is fine; Off isn't.";
        return "Working. Google Messages' notifications must stay on (Silent is fine).";
    }
}
