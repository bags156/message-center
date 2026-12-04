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
 * Who's waiting for a reply, for the side panel's handle (it shows their faces in place of
 * bubbles): chats a new text arrived in, until you read them or reply; and chats you asked to be
 * reminded about from the panel, until you reply, from now or from a time you picked. Kept so they
 * survive a restart; a timed one is woken by an alarm. Any thread.
 */
final class EdgeReminders {
    private EdgeReminders() {}

    /** Settings: faces on the handle (on unless turned off), and a peek at each new text (off unless turned on). */
    static final String FACES = "edge_faces", PEEK = "edge_peek";
    private static final String PREFS = "edge_reminders", WAITING = "waiting", REMIND = "remind";
    private static final int ALARM = 0x4875;

    private static SharedPreferences paired(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean faces(Context c) { return paired(c).getBoolean(FACES, true); }
    static boolean peek(Context c) { return paired(c).getBoolean(PEEK, false); }

    private static Map<String, Long> read(Context c, String key) {
        Map<String, Long> out = new HashMap<>();
        try { JSONObject o = new JSONObject(prefs(c).getString(key, "{}")); for (Iterator<String> k = o.keys(); k.hasNext();) { String id = k.next(); out.put(id, o.optLong(id)); } }
        catch (Exception ignored) {}
        return out;
    }
    private static void write(Context c, String key, Map<String, Long> m) { prefs(c).edit().putString(key, new JSONObject(m).toString()).apply(); }

    /** A new text in this chat (not a muted or snoozed one). */
    static synchronized void arrived(Context c, String chat, long at) {
        if (chat == null || chat.isEmpty()) return;
        Map<String, Long> w = read(c, WAITING); w.put(chat, at); write(c, WAITING, w);
    }
    /** Read (in the app, on the phone, in the reply window): no longer waiting, though a reminder you set stays. */
    static synchronized void seen(Context c, String chat) {
        Map<String, Long> w = read(c, WAITING); if (w.remove(chat) != null) write(c, WAITING, w);
    }
    /** You replied: nothing to remind you about in this chat. */
    static synchronized void replied(Context c, String chat) {
        Map<String, Long> w = read(c, WAITING), r = read(c, REMIND);
        boolean a = w.remove(chat) != null, b = r.remove(chat) != null;
        if (a) write(c, WAITING, w);
        if (b) { write(c, REMIND, r); schedule(c); }
    }
    /** Keep this chat's face on the handle until you reply: from now (at 0) or from a time. */
    static synchronized void remind(Context c, String chat, long at, long now) {
        Map<String, Long> r = read(c, REMIND); r.put(chat, at <= 0 ? now : at); write(c, REMIND, r); schedule(c);
    }
    static synchronized void stop(Context c, String chat) {
        Map<String, Long> r = read(c, REMIND); if (r.remove(chat) != null) { write(c, REMIND, r); schedule(c); }
    }
    static synchronized boolean reminding(Context c, String chat) { return read(c, REMIND).containsKey(chat); }
    static synchronized Map<String, Long> waiting(Context c) { return read(c, WAITING); }
    static synchronized Map<String, Long> reminders(Context c) { return read(c, REMIND); }
    /** Lets go of waiting chats that have since been read. */
    static synchronized void keepOnly(Context c, java.util.Set<String> stillUnread) {
        Map<String, Long> w = read(c, WAITING);
        if (w.keySet().removeIf(id -> !stillUnread.contains(id))) write(c, WAITING, w);
    }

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
