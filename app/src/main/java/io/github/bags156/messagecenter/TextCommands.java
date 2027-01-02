package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.BatteryManager;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Commands people can text this phone (Settings › Text commands). /findme is FindMyPhone's. The rest,
 * each off until you turn it on, work in one-on-one chats:
 * /urgent and a message (someone pinned): rings once, even on silent, and shows their message.
 * /where and the code word (anyone): texts back where the phone is; you're told each time.
 * /remind and what and when (someone pinned): a reminder on this phone then ("/remind call mom at 5").
 * /help (someone pinned): the list of what they can use.
 * A command that isn't allowed is left as an ordinary message. Diagnostics never record the words.
 */
final class TextCommands {
    static final String URGENT = "urgent", WHERE = "where", REMIND = "remind", HELP = "help", FINDME = "findme";
    static final long URGENT_MS = 8_000;
    private static final String NOTICE_CHANNEL = "text_commands", URGENT_CHANNEL = "urgent";

    static boolean on(Context c, String cmd) { return FINDME.equals(cmd) ? FindMyPhone.on(c) : FindMyPhone.prefs(c).getBoolean(cmd + "_on", false); }
    static void setOn(Context c, String cmd, boolean on) {
        if (FINDME.equals(cmd)) FindMyPhone.setOn(c, on); else FindMyPhone.prefs(c).edit().putBoolean(cmd + "_on", on).apply();
    }

    // ---- Reading a text (plain Java) ----
    /** The command a text starts with (FINDME, URGENT, WHERE, REMIND, HELP), or "" if it isn't one. */
    static String name(String text) {
        String t = text == null ? "" : text.trim();
        if (!t.startsWith("/")) return "";
        int end = 1;
        while (end < t.length() && Character.isLetter(t.charAt(end))) end++;
        if (end < t.length() && !Character.isWhitespace(t.charAt(end)) && "?!.:,".indexOf(t.charAt(end)) < 0) return "";
        String w = t.substring(1, end).toLowerCase(Locale.ROOT);
        switch (w) { case FINDME: case URGENT: case WHERE: case REMIND: case HELP: return w; default: return ""; }
    }
    /** What comes after the command ("call mom at 5" in "/remind call mom at 5"). */
    static String rest(String text) {
        String t = text == null ? "" : text.trim();
        int end = 1;
        while (end < t.length() && Character.isLetter(t.charAt(end))) end++;
        return t.substring(Math.min(end, t.length())).replaceAll("^[?!.:,]+", "").trim();
    }
    /** Whether what came after the command is the code word (any case, quotes allowed). False with no code word set. */
    static boolean isWord(String rest, String word) {
        String w = FindMyPhone.cleanWord(word);
        return w != null && !w.isEmpty() && FindMyPhone.unquote(rest == null ? "" : rest.trim()).equalsIgnoreCase(w);
    }

    /** What to remind about and when. at 0: now. */
    static final class Ask { final String what; final long at; Ask(String what, long at) { this.what = what; this.at = at; } }
    private static final Pattern IN = Pattern.compile("(?i)\\s*\\bin\\s+(an?|\\d{1,3})\\s*(minutes?|mins?|m|hours?|hrs?|h)\\.?\\s*$");
    private static final Pattern AT = Pattern.compile("(?i)\\s*(?:\\b(today|tonight|tomorrow)\\s+)?(\\bat\\s+)?\\b(noon|midnight|(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?)(?:\\s+(today|tonight|tomorrow))?\\.?\\s*$");
    private static final Pattern DAY = Pattern.compile("(?i)\\s*\\b(tonight|tomorrow)\\.?\\s*$");
    /**
     * "/remind …" read: what (without "me to" and the time) and when. Times: "in 20 minutes", "in an
     * hour", "at 5" (afternoon for 1–6), "at 9:30am", "5pm", "noon", "tomorrow at 9", "tonight" (8 PM),
     * "tomorrow" (9 AM). No time: now. null when there's nothing to remind about.
     */
    static Ask remind(String rest, long now, TimeZone zone) {
        String t = rest == null ? "" : rest.trim();
        long at = 0;
        Matcher m;
        if ((m = IN.matcher(t)).find()) {
            int n = m.group(1).matches("\\d+") ? Integer.parseInt(m.group(1)) : 1;
            boolean hours = m.group(2).toLowerCase(Locale.ROOT).startsWith("h");
            if (n > 0 && n <= (hours ? 48 : 600)) { at = now + n * (hours ? 3_600_000L : 60_000L); t = t.substring(0, m.start()); }
        } else if ((m = AT.matcher(t)).find() && timeWords(m)) {
            long when = clock(m, now, zone);
            if (when > 0) { at = when; t = t.substring(0, m.start()); }
        } else if ((m = DAY.matcher(t)).find()) {
            Calendar cal = Calendar.getInstance(zone); cal.setTimeInMillis(now);
            boolean tomorrow = m.group(1).equalsIgnoreCase("tomorrow");
            if (tomorrow) cal.add(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, tomorrow ? 9 : 20); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
            at = cal.getTimeInMillis() > now ? cal.getTimeInMillis() : now + 3_600_000L;
            t = t.substring(0, m.start());
        }
        String what = t.trim().replaceAll("(?i)^(me\\s+to|to|me)\\s+", "").replaceAll("[\\s,;:–—-]+$", "").trim();
        return what.isEmpty() ? null : new Ask(what, at);
    }
    /** A trailing number counts as a time only with "at", am/pm, a day, minutes ("5:30"), or noon/midnight: "buy 2" isn't 2 o'clock. */
    private static boolean timeWords(Matcher m) {
        return m.group(2) != null || m.group(6) != null || m.group(1) != null || m.group(7) != null || m.group(5) != null || m.group(4) == null;
    }
    private static long clock(Matcher m, long now, TimeZone zone) {
        String token = m.group(3).toLowerCase(Locale.ROOT);
        String day = m.group(1) != null ? m.group(1) : m.group(7);
        day = day == null ? "" : day.toLowerCase(Locale.ROOT);
        int hour, minute = 0;
        boolean ambiguous = false;
        if (token.equals("noon")) hour = 12;
        else if (token.equals("midnight")) { hour = 0; if (day.isEmpty()) day = "tomorrow"; }
        else {
            hour = Integer.parseInt(m.group(4));
            if (m.group(5) != null) minute = Integer.parseInt(m.group(5));
            String ampm = m.group(6) == null ? "" : m.group(6).toLowerCase(Locale.ROOT).replace(".", "");
            if (hour > 23 || minute > 59) return 0;
            if (ampm.equals("pm") && hour < 12) hour += 12;
            else if (ampm.equals("am") && hour == 12) hour = 0;
            else if (ampm.isEmpty() && hour >= 1 && hour <= 12) {
                if (day.equals("tonight") || (hour <= 6 && hour >= 1)) hour = hour == 12 ? 12 : hour + 12;
                else ambiguous = hour != 12;
            }
            if (!ampm.isEmpty() && hour > 23) return 0;
        }
        Calendar cal = Calendar.getInstance(zone); cal.setTimeInMillis(now);
        if (day.equals("tomorrow")) cal.add(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        long when = cal.getTimeInMillis();
        if (when > now) return when;
        if (day.equals("tomorrow")) return 0;
        // "at 9" at 10 AM means 9 PM; at 10 PM, 9 tomorrow morning.
        if (ambiguous) { Calendar pm = (Calendar) cal.clone(); pm.add(Calendar.HOUR_OF_DAY, 12); if (pm.getTimeInMillis() > now) return pm.getTimeInMillis(); }
        cal.add(Calendar.DAY_OF_MONTH, 1);
        return cal.getTimeInMillis();
    }
    /** "at 5:00 PM", "tomorrow at 9:00 AM" or "Monday at 9:00 AM", for the reply. */
    static String when(long at, long now, TimeZone zone) {
        SimpleDateFormat time = new SimpleDateFormat("h:mm a", Locale.US); time.setTimeZone(zone);
        Calendar a = Calendar.getInstance(zone), n = Calendar.getInstance(zone); a.setTimeInMillis(at); n.setTimeInMillis(now);
        int days = (int) Math.round((startOfDay(a) - startOfDay(n)) / 86_400_000.0);
        String clock = time.format(at);
        if (days == 0) return "at " + clock;
        if (days == 1) return "tomorrow at " + clock;
        SimpleDateFormat weekday = new SimpleDateFormat("EEEE", Locale.US); weekday.setTimeZone(zone);
        return weekday.format(at) + " at " + clock;
    }
    private static long startOfDay(Calendar c) {
        Calendar d = (Calendar) c.clone(); d.set(Calendar.HOUR_OF_DAY, 0); d.set(Calendar.MINUTE, 0); d.set(Calendar.SECOND, 0); d.set(Calendar.MILLISECOND, 0);
        return d.getTimeInMillis();
    }
    /** /help's answer: what that person can use (only what's on), or "" for nothing. */
    static String helpText(boolean findme, boolean urgent, boolean where, boolean remind) {
        StringBuilder b = new StringBuilder();
        if (findme) b.append("\n/findme: makes my phone ring");
        if (urgent) b.append("\n/urgent and a message: gets through even when my phone's on silent");
        if (remind) b.append("\n/remind and what and when, like /remind call mom at 5");
        if (where) b.append("\n/where and the code word: where my phone is");
        return b.length() == 0 ? "" : "Texts you can send me:" + b;
    }
    /** "📍 My phone is here (±20 m, just now): <map link>", for /where. Plain Java. */
    static String whereText(double lat, double lng, float accuracy, long fixAt, long now, int battery) {
        long mins = Math.max(0, (now - fixAt) / 60_000);
        String age = mins < 2 ? "just now" : mins < 120 ? mins + " min ago" : (mins / 60) + " hours ago";
        String acc = accuracy > 0 ? "\u00b1" + Math.round(accuracy) + " m, " : "";
        return "\uD83D\uDCCD My phone is here (" + acc + age + "): " + String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", lat, lng)
            + (battery >= 0 ? " \u00b7 battery " + battery + "%" : "");
    }

    // ---- A text arriving ----
    /**
     * A new message: runs the command in it if this sender may use it, and returns true so it isn't
     * notified as a plain message. Not allowed, not on, or not a command: false.
     */
    static boolean arrived(Context c, PairedStore store, JSONObject m, JSONObject chat) {
        try {
            String text = PairedProtocol.text(m), cmd = name(text);
            if (cmd.isEmpty()) return false;
            if (FINDME.equals(cmd)) return FindMyPhone.arrived(c, store, m, chat);
            if (!on(c, cmd) || PairedProtocol.outgoing(m, chat)) return false;
            long now = System.currentTimeMillis();
            if (now - PairedProtocol.time(m) > FindMyPhone.FRESH_MS) return false;
            if (chat == null || PairedProtocol.other(chat) == null) return false; // one-on-one chats only
            String chatId = m.optString("conversationID"), rest = rest(text);
            boolean allowed = WHERE.equals(cmd) ? isWord(rest, FindMyPhone.word(c)) : FindMyPhone.pinnedSender(c, store, m, chat);
            if (!allowed) { Diagnostics.note("Text commands: a /" + cmd + " from someone who can't use it"); return false; }
            if (HELP.equals(cmd) && SharedQueue.on(c, chatId)) return false; // the queue answers /help while it's on
            SharedPreferences p = FindMyPhone.prefs(c);
            String id = m.optString("messageID"), seen = p.getString("seen_ids", "");
            if (("," + seen).contains("," + id + ",")) return true;
            String kept = (seen + id + ",");
            if (kept.length() > 2000) kept = kept.substring(kept.indexOf(',', kept.length() - 2000) + 1);
            long gap = REMIND.equals(cmd) ? 10_000 : FindMyPhone.AGAIN_MS;
            boolean again = now - p.getLong("at_" + cmd, 0) < gap;
            p.edit().putString("seen_ids", kept).putLong("at_" + cmd, again ? p.getLong("at_" + cmd, 0) : now).apply();
            if (again) { Diagnostics.note("Text commands: another /" + cmd + " right after one; skipped"); return true; }
            String who = PairedProtocol.title(chat);
            if (who.isEmpty()) who = "someone";
            Diagnostics.note("Text commands: /" + cmd);
            switch (cmd) {
                case URGENT: urgent(c, chatId, id, who, rest); break;
                case WHERE: where(c, chatId, who); break;
                case REMIND: remind(c, chatId, id, who, rest, now); break;
                case HELP: help(c, chatId); break;
                default: return false;
            }
            return true;
        } catch (Exception e) {
            Diagnostics.note("Text commands: a message couldn't be read: " + e.getClass().getSimpleName());
            return false;
        }
    }

    private static void reply(Context c, String chat, String text) {
        PairedService.sendOrQueue(c, chat, text, "", (v, e) -> { if (!e.isEmpty()) Diagnostics.note("Text commands: the reply didn't send"); });
    }
    private static PendingIntent openChat(Context c, String chat, String message, int code) {
        Intent open = new Intent(c, PairedActivity.class).setAction(PairedActivity.OPEN_CHAT)
            .setData(Uri.parse("messagecenter://text-command/" + chat + "/" + message)).putExtra("chat", chat).putExtra("message", message)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, code, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static boolean canNotify(Context c) { return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED; }

    /** /urgent: the chime for a few seconds at full volume (through silent), and their message up front. */
    private static void urgent(Context c, String chat, String message, String who, String words) {
        FindMyPhone.sound(c, URGENT_MS, false);
        if (canNotify(c)) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(URGENT_CHANNEL, "Urgent texts", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("When someone you've pinned texts /urgent"); ch.setSound(null, null); ch.setBypassDnd(true);
            nm.createNotificationChannel(ch);
            String title = NotificationPrivacy.showName(c, chat) ? "\uD83D\uDEA8 Urgent from " + who : "\uD83D\uDEA8 Urgent message";
            String body = NotificationPrivacy.showText(c, chat) && !words.isEmpty() ? words : "Tap to open the chat";
            Notification n = new Notification.Builder(c, URGENT_CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body)).setCategory(Notification.CATEGORY_MESSAGE).setAutoCancel(true)
                .setContentIntent(openChat(c, chat, message, 0x7e01)).build();
            try { nm.notify(("urgent:" + chat).hashCode(), n); } catch (Exception ignored) {}
        }
        reply(c, chat, "\uD83D\uDEA8 Got it. My phone is ringing, so I'll see this.");
    }

    /** /where: the phone's location (a fresh fix if it comes quickly, else the latest), and a notice for you. */
    private static void where(Context c, String chat, String who) {
        boolean allowed = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (!allowed || lm == null || !lm.isLocationEnabled()) {
            reply(c, chat, "\uD83D\uDCCD My phone can't share its location right now.");
            notice(c, "\uD83D\uDCCD " + who + " asked where your phone is", "Message Center can't see your location, so it said it couldn't. Turn on /where in Settings to allow it.");
            return;
        }
        AtomicBoolean answered = new AtomicBoolean();
        java.util.function.Consumer<Location> answer = fresh -> {
            if (!answered.compareAndSet(false, true)) return;
            Location l = fresh != null ? fresh : latestFix(lm);
            if (l == null) { reply(c, chat, "\uD83D\uDCCD My phone couldn't find its location just now."); notice(c, "\uD83D\uDCCD " + who + " asked where your phone is", "It couldn't get a location to send."); return; }
            reply(c, chat, whereText(l.getLatitude(), l.getLongitude(), l.hasAccuracy() ? l.getAccuracy() : 0, l.getTime(), System.currentTimeMillis(), battery(c)));
            notice(c, "\uD83D\uDCCD Your location was sent to " + who, "They texted /where with your code word.");
        };
        try {
            String provider = lm.hasProvider(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER : lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            lm.getCurrentLocation(provider, null, c.getMainExecutor(), answer::accept);
        } catch (Exception e) { answer.accept(null); return; }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> answer.accept(null), 25_000);
    }
    private static Location latestFix(LocationManager lm) {
        Location best = null;
        try { for (String p : lm.getProviders(true)) { Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } }
        catch (SecurityException ignored) {}
        return best;
    }

    /** /remind: a reminder on this phone at the time they said (now if none), opening the chat at their text. */
    private static void remind(Context c, String chat, String message, String who, String rest, long now) {
        Ask ask = remind(rest, now, TimeZone.getDefault());
        if (ask == null) { reply(c, chat, "\u23F0 What should the reminder say? Like: /remind call mom at 5"); return; }
        long at = ask.at == 0 ? now + 2_000 : ask.at;
        Reminders.add(c, chat, message, ask.what, "From " + who, at);
        reply(c, chat, "\u23F0 Got it. Reminder set " + (ask.at == 0 ? "for now" : when(at, now, TimeZone.getDefault())) + ": " + ask.what);
    }

    private static void help(Context c, String chat) {
        String text = helpText(FindMyPhone.on(c), on(c, URGENT), on(c, WHERE) && !FindMyPhone.word(c).isEmpty(), on(c, REMIND));
        if (!text.isEmpty()) reply(c, chat, text);
    }

    /** A quiet notice for you (what a command did). */
    private static void notice(Context c, String title, String text) {
        if (!canNotify(c)) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(NOTICE_CHANNEL, "Text commands", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("When someone uses /where on your phone");
        nm.createNotificationChannel(ch);
        Notification n = new Notification.Builder(c, NOTICE_CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build();
        try { nm.notify(("notice:" + title).hashCode(), n); } catch (Exception ignored) {}
    }
    private static int battery(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }
}
