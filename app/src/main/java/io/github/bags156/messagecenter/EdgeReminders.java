package io.github.bags156.messagecenter;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * What the side panel's Missed tab keeps: reminders you set by holding a chat (until you reply,
 * from now or from a time you picked; a timed one is woken by an alarm), and chats you dismissed
 * (hidden until a newer message comes). Kept so they survive a restart. Any thread.
 */
final class EdgeReminders {
    private EdgeReminders() {}

    /** Settings: a green handle and a Missed tab (on unless turned off), and a peek at each new text (off unless turned on). */
    static final String MISSED = "edge_missed", PEEK = "edge_peek";
    private static final String PREFS = "edge_reminders", REMIND = "remind", DISMISSED = "dismissed", MISSED_AT = "missed_at";
    private static final int ALARM = 0x4875;

    private static SharedPreferences paired(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean missed(Context c) { return paired(c).getBoolean(MISSED, true); }
    static boolean peek(Context c) { return paired(c).getBoolean(PEEK, false); }

    private static Map<String, Long> read(Context c, String key) {
        Map<String, Long> out = new HashMap<>();
        try { JSONObject o = new JSONObject(prefs(c).getString(key, "{}")); for (Iterator<String> k = o.keys(); k.hasNext();) { String id = k.next(); out.put(id, o.optLong(id)); } }
        catch (Exception ignored) {}
        return out;
    }
    private static void write(Context c, String key, Map<String, Long> m) { prefs(c).edit().putString(key, new JSONObject(m).toString()).apply(); }

    /** You replied: nothing to remind you about in this chat. */
    static synchronized void replied(Context c, String chat) {
        Map<String, Long> r = read(c, REMIND);
        if (r.remove(chat) != null) { write(c, REMIND, r); schedule(c); }
    }
    /** Dismissed from the Missed tab: hidden until a newer message comes (and a reminder on it stops). */
    static synchronized void dismiss(Context c, String chat, long at) {
        Map<String, Long> d = read(c, DISMISSED); d.put(chat, at);
        // Only the last few hundred matter (anything older is past the week the tab looks back over).
        if (d.size() > 400) { long cut = at - EdgePanelPlan.MISSED_DAYS_MS; d.values().removeIf(t -> t < cut); }
        write(c, DISMISSED, d);
        Map<String, Long> r = read(c, REMIND); if (r.remove(chat) != null) { write(c, REMIND, r); schedule(c); }
    }
    static synchronized Map<String, Long> dismissed(Context c) { return read(c, DISMISSED); }
    /** What's under Missed now, by chat, with its newest message's time: kept so a chat read since stays until you answer. */
    static synchronized Map<String, Long> missedAt(Context c) { return read(c, MISSED_AT); }
    static synchronized void setMissedAt(Context c, Map<String, Long> now) { if (!now.equals(read(c, MISSED_AT))) write(c, MISSED_AT, now); }
    /** Keep this chat's face on the handle until you reply: from now (at 0) or from a time. */
    static synchronized void remind(Context c, String chat, long at, long now) {
        Map<String, Long> r = read(c, REMIND); r.put(chat, at <= 0 ? now : at); write(c, REMIND, r); schedule(c);
    }
    /** Out of the way until a time: off Missed now (a newer message brings it back sooner), on the handle again then. */
    static synchronized void later(Context c, String chat, long at, long now) { dismiss(c, chat, now); remind(c, chat, at, now); }
    static synchronized void stop(Context c, String chat) {
        Map<String, Long> r = read(c, REMIND); if (r.remove(chat) != null) { write(c, REMIND, r); schedule(c); }
    }
    static synchronized boolean reminding(Context c, String chat) { return read(c, REMIND).containsKey(chat); }
    static synchronized Map<String, Long> reminders(Context c) { return read(c, REMIND); }
    /** Wakes the handle for the next reminder still to come (or cancels the wake-up when there's none). */
    static synchronized void schedule(Context c) {
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        for (long at : read(c, REMIND).values()) if (at > now) next = Math.min(next, at);
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        PendingIntent wake = PendingIntent.getBroadcast(c, ALARM, new Intent(c, EdgeReminderReceiver.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (alarms == null) return;
        if (next == Long.MAX_VALUE) alarms.cancel(wake); else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, wake);
    }

}
