package io.github.bags156.messagecenter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import java.util.Locale;
import org.json.JSONObject;

/**
 * /findme: a text that makes this phone ring so you can find it. Someone whose chat you've pinned can
 * send just "/findme"; anyone can send "/findme" and the code word set in Settings (one word, any
 * case). It chimes on the alarm channel at full volume, so it rings on silent and through Do Not
 * Disturb (unless alarms are blocked there), and vibrates, for 2 minutes (time to walk the house)
 * or until "Found it" or a volume key. The chime repeats every 2.4 s. The alarm volume goes back after. It answers "Ringing now 🔔 · battery 64%", at most
 * once a minute. Diagnostics never record the words.
 */
public final class FindMyPhone extends BroadcastReceiver {
    static final String FOUND = "io.github.bags156.messagecenter.FOUND_IT";
    static final String CHANNEL = "find_phone";
    static final int NOTIFICATION = 0xf1d0;
    static final long RING_MS = 2 * 60_000, AGAIN_MS = 60_000, FRESH_MS = 15 * 60_000;
    private static final String PREFS = "find_phone";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static boolean on(Context c) { return prefs(c).getBoolean("on", true); }
    static void setOn(Context c, boolean on) { prefs(c).edit().putBoolean("on", on).apply(); }
    /** The code word ("" for none), as it was typed. */
    static String word(Context c) { return prefs(c).getString("word", ""); }
    /** Saves the code word: "" clears it; false (and nothing saved) if it isn't one word. */
    static boolean setWord(Context c, String word) {
        String w = cleanWord(word);
        if (w == null) return false;
        prefs(c).edit().putString("word", w).apply();
        return true;
    }

    // ---- What a text asks for (plain Java) ----
    static final int NONE = 0, BARE = 1, WORD = 2, OTHER = 3;
    /** A code word as saved: trimmed, quotes off; null when it has a space in it or is too long. */
    static String cleanWord(String word) {
        String w = unquote(word == null ? "" : word.trim());
        if (w.length() > 40 || w.matches(".*\\s.*")) return null;
        return w;
    }
    static String unquote(String s) { return s.replaceAll("^[\"'\u201c\u201d\u2018\u2019]+|[\"'\u201c\u201d\u2018\u2019]+$", "").trim(); }
    /**
     * NONE: not /findme. BARE: "/findme" alone. WORD: "/findme" and the code word (any case, quotes
     * allowed). OTHER: "/findme" and something else.
     */
    static int ask(String text, String word) {
        String t = text == null ? "" : text.trim();
        if (!t.toLowerCase(Locale.ROOT).startsWith("/findme")) return NONE;
        String rest = t.substring("/findme".length());
        if (!rest.isEmpty() && !Character.isWhitespace(rest.charAt(0))) return NONE; // "/findmenow"
        rest = unquote(rest.trim());
        if (rest.isEmpty()) return BARE;
        String w = cleanWord(word);
        return w != null && !w.isEmpty() && rest.equalsIgnoreCase(w) ? WORD : OTHER;
    }
    /** Rings for the code word from anyone, or any /findme from someone pinned. */
    static boolean allowed(int kind, boolean pinned) { return kind == WORD || (pinned && (kind == BARE || kind == OTHER)); }

    // ---- A text arriving ----
    /**
     * A new message: if it's a /findme this phone should answer, rings and replies, and returns true so
     * it isn't notified as a message. Old ones (over 15 minutes) and repeats are left alone.
     */
    static boolean arrived(Context c, PairedStore store, JSONObject m, JSONObject chat) {
        try {
            if (!on(c) || PairedProtocol.outgoing(m, chat)) return false;
            int kind = ask(PairedProtocol.text(m), word(c));
            if (kind == NONE) return false;
            if (System.currentTimeMillis() - PairedProtocol.time(m) > FRESH_MS) return false;
            boolean pinned = pinnedSender(c, store, m, chat);
            if (!allowed(kind, pinned)) { Diagnostics.note("Find my phone: a /findme without the code word, from someone not pinned"); return false; }
            SharedPreferences p = prefs(c);
            String id = m.optString("messageID");
            if (id.equals(p.getString("last_id", ""))) return true;
            long now = System.currentTimeMillis();
            boolean again = now - p.getLong("last_at", 0) < AGAIN_MS;
            p.edit().putString("last_id", id).putLong("last_at", again ? p.getLong("last_at", 0) : now).apply();
            if (again) { Diagnostics.note("Find my phone: another /findme within a minute; already on it"); return true; }
            Diagnostics.note("Find my phone: ringing (" + (kind == WORD ? "code word" : "pinned contact") + ")");
            String chatId0 = m.optString("conversationID");
            ring(c, chat != null && NotificationPrivacy.showName(c, chatId0) ? PairedProtocol.title(chat) : "");
            int battery = battery(c);
            String chatId = m.optString("conversationID");
            PairedService.sendOrQueue(c, chatId, "Ringing now \uD83D\uDD14" + (battery >= 0 ? " \u00b7 battery " + battery + "%" : ""), "", (v, e) -> {
                if (!e.isEmpty()) Diagnostics.note("Find my phone: the reply didn't send");
            });
            return true;
        } catch (Exception e) {
            Diagnostics.note("Find my phone: a message couldn't be read: " + e.getClass().getSimpleName());
            return false;
        }
    }
    /** Whether the sender is someone whose one-on-one chat is pinned (the chat itself, or theirs when they write in a group). */
    static boolean pinnedSender(Context c, PairedStore store, JSONObject m, JSONObject chat) {
        ChatSettings settings = new ChatSettings(c);
        if (chat != null && PairedProtocol.other(chat) != null && settings.pinned(chat)) return true;
        JSONObject who = chat == null ? null : PairedProtocol.participant(chat, m.optString("participantID"));
        String number = PairedProtocol.number(who);
        if (number.isEmpty() || store == null) return false;
        for (JSONObject g : store.chats("", 0)) {
            JSONObject other = PairedProtocol.other(g);
            if (other != null && settings.pinned(g) && ChatText.sameNumber(number, PairedProtocol.number(other))) return true;
        }
        return false;
    }
    private static int battery(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }

    // ---- Ringing (main thread) ----
    // Made when first needed, so the plain-Java parts work in unit tests.
    private static Handler main;
    private static Handler main() { if (main == null) main = new Handler(Looper.getMainLooper()); return main; }
    private static AudioTrack track;
    private static Vibrator vibrator;
    private static BroadcastReceiver volumeKeys;
    private static int savedVolume = -1, fullVolume = -1;
    private static Context app;
    private static final Runnable TIME_UP = () -> stopNow(null);
    private static boolean alertShown;
    static boolean ringing() { return track != null; }

    /** Chimes at full alarm volume and vibrates for 2 minutes (again from the start if it's already going), with the "Here I am!" alert. */
    static void ring(Context context) { ring(context, ""); }
    /** who: shown on the alert ("Hannah is looking for this phone"), or "" for no name. */
    static void ring(Context context, String who) { alertWho = who == null ? "" : who; sound(context, RING_MS, true); }
    private static String alertWho = "";
    /** Whether Android lets the alert fill the screen over the lock screen (Settings › Apps › Special app access › Full screen notifications). */
    static boolean canFullScreen(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 34) return true; // before Android 14 it's allowed with the permission
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm == null || nm.canUseFullScreenIntent();
    }
    /**
     * The chime at full alarm volume, with vibration, for ms (from now, if it's already going). alert:
     * show the /findme alert (tap it to stop); /urgent shows its own notification instead.
     */
    static void sound(Context context, long ms, boolean alert) {
        Context c = context.getApplicationContext();
        app = c;
        main().post(() -> {
            main().removeCallbacks(TIME_UP);
            main().postDelayed(TIME_UP, ms);
            if (alert) { showAlert(c); alertShown = true; }
            if (track != null) return;
            AudioManager am = c.getSystemService(AudioManager.class);
            try {
                savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                fullVolume = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, fullVolume, 0);
            } catch (Exception e) { Diagnostics.note("Find my phone: couldn't turn the alarm volume up"); }
            try {
                short[] pcm = chime(44_100);
                track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(44_100).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.length * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
                track.write(pcm, 0, pcm.length);
                track.setLoopPoints(0, pcm.length, -1);
                track.play();
            } catch (Exception e) { Diagnostics.note("Find my phone: the chime couldn't play: " + e.getClass().getSimpleName()); if (track != null) track.release(); track = null; }
            try {
                VibratorManager vm = c.getSystemService(VibratorManager.class);
                vibrator = vm == null ? null : vm.getDefaultVibrator();
                if (vibrator != null) vibrator.vibrate(VibrationEffect.createWaveform(new long[] { 0, 700, 500 }, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
            } catch (Exception ignored) {}
            // A volume key (it changes the alarm volume while the chime plays) means "found it".
            volumeKeys = new BroadcastReceiver() {
                @Override public void onReceive(Context k, Intent i) {
                    if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_ALARM) return;
                    if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", fullVolume) != fullVolume) stopNow(c);
                }
            };
            try { c.registerReceiver(volumeKeys, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"), Context.RECEIVER_EXPORTED); } catch (Exception e) { volumeKeys = null; }
        });
    }
    static void stop(Context c) { main().post(() -> stopNow(c.getApplicationContext())); }
    private static void stopNow(Context given) {
        main().removeCallbacks(TIME_UP);
        Context c = given != null ? given : app;
        if (volumeKeys != null && c != null) { try { c.unregisterReceiver(volumeKeys); } catch (Exception ignored) {} }
        volumeKeys = null;
        if (track != null) { try { track.stop(); } catch (Exception ignored) {} track.release(); track = null; }
        if (vibrator != null) { try { vibrator.cancel(); } catch (Exception ignored) {} vibrator = null; }
        if (c != null) {
            if (savedVolume >= 0) { try { c.getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0); } catch (Exception ignored) {} }
            if (alertShown) c.getSystemService(NotificationManager.class).cancel(NOTIFICATION);
        }
        if (alertShown) FindMeAlert.close();
        alertShown = false;
        savedVolume = -1;
    }
    @Override public void onReceive(Context c, Intent i) { if (FOUND.equals(i.getAction())) stop(c); }

    /**
     * The alert while it rings: on the lock screen, a full-screen "Here I am!" with Found it (FindMeAlert);
     * with the phone in use, a popup with Found it. Shown in full on the lock screen. Its own channel,
     * silent (the chime is the sound).
     */
    private static void showAlert(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Find my phone", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("While your phone rings from a /findme text");
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setBypassDnd(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        PendingIntent found = PendingIntent.getBroadcast(c, 0, new Intent(c, FindMyPhone.class).setAction(FOUND), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent screen = PendingIntent.getActivity(c, 1, new Intent(c, FindMeAlert.class).putExtra(FindMeAlert.WHO, alertWho)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String line = alertWho.isEmpty() ? "Someone's looking for this phone." : alertWho + " is looking for this phone.";
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Here I am! \uD83D\uDD14").setContentText(line + " Tap Found it, or press a volume key.")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true)
            .setContentIntent(found).setDeleteIntent(found).setFullScreenIntent(screen, true)
            .addAction(new Notification.Action.Builder(null, "Found it", found).build()).build();
        try { nm.notify(NOTIFICATION, n); } catch (Exception ignored) {}
    }

    /**
     * A four-note chime (C, E, G, high C) in the middle of the range with overtones, then a pause: 2.4 s
     * of 16-bit mono at the given rate. Lower and richer than a beep, so it's easier to tell where it's
     * coming from and it carries through a couch cushion or a bag.
     */
    static short[] chime(int rate) {
        int n = (int) (rate * 2.4);
        double[] buf = new double[n];
        double[] notes = { 523.25, 659.25, 783.99, 1046.5 };
        for (int k = 0; k < notes.length; k++) {
            int start = (int) (rate * 0.16 * k);
            for (int i = start; i < n; i++) {
                double t = (i - start) / (double) rate;
                double env = Math.exp(-t * 3.0) * Math.min(1, t / 0.004);
                double f = 2 * Math.PI * notes[k] * t;
                buf[i] += env * (Math.sin(f) + 0.5 * Math.sin(2 * f) * Math.exp(-t * 2.0) + 0.25 * Math.sin(3 * f) * Math.exp(-t * 4.0));
            }
        }
        double peak = 0;
        for (double v : buf) peak = Math.max(peak, Math.abs(v));
        short[] out = new short[n];
        for (int i = 0; i < n; i++) out[i] = (short) Math.round(buf[i] / (peak == 0 ? 1 : peak) * 0.9 * Short.MAX_VALUE);
        return out;
    }
}
