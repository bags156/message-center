package io.github.bags156.messagecenter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.List;

/**
 * "Download all photos" in a chat's Shared page: every photo there that isn't on this phone, fetched in
 * the background, two at a time. One Google still has downloads straight away; one it doesn't (older ones,
 * or ones that came with only a preview) is asked of your phone, which sends it again, and is downloaded
 * when its message updates. It isn't tied to the screen: leave it and it carries on, and a notification
 * says how it went. Downloads then stay full size for 30 days (KeepPlan), and a small preview after that.
 */
final class PhotoGrab {
    interface Watcher { boolean showing(String chat); void progress(); void landed(JSONObject media); void done(String chat, int got, int missed); }

    private static final String CHANNEL = "photo_downloads";
    private static final int NOTIFICATION_ID = 0x9a0b;
    private static final int AT_ONCE = 2;
    /** How long to wait for the phone to send one it was asked for, checking every few seconds. */
    private static final long PHONE_WAIT_MS = 120_000, CHECK_MS = 4_000;
    private static final Handler main = new Handler(Looper.getMainLooper());

    static volatile String chat;
    static volatile String chatName = "";
    static volatile int total, got, missed;
    private static volatile boolean stopping;
    private static int inFlight;
    private static final ArrayDeque<JSONObject> queue = new ArrayDeque<>();
    static volatile Watcher watcher;

    /** Why ones weren't got, counted for the report (numbers only). */
    private static int fromGoogle, fromPhone, refused, noAnswer, notOnPhone;

    static boolean busy(String id) { String now = chat; return now != null && now.equals(id); }
    static void stop() { stopping = true; }

    /** A photo's place in its message: stays the same when your phone sends it again (its download name doesn't). */
    static String key(JSONObject media) { return media.optString("_message") + ":" + media.optString("_part"); }

    /** Is this photo on the phone, full size? Checked against its message as it is now (a copy from the phone downloads under a new name). */
    static boolean here(Context context, JSONObject media) {
        return MediaCache.file(context, media, false).isFile() || MediaCache.file(context, latest(context, media), false).isFile();
    }

    /** Starts downloading these (photos only; ones already here are counted as done). False if it's busy. Main thread. */
    static boolean start(Context context, String id, String name, List<JSONObject> media) {
        if (chat != null) return false;
        Context app = context.getApplicationContext();
        chat = id; chatName = name == null ? "" : name; total = 0; got = 0; missed = 0; stopping = false; inFlight = 0; queue.clear();
        fromGoogle = 0; fromPhone = 0; refused = 0; noAnswer = 0; notOnPhone = 0;
        for (JSONObject m : media) {
            if (!"image".equals(PairedProtocol.mediaKind(m))) continue;
            total++;
            if (here(app, m)) got++; else queue.add(m);
        }
        Diagnostics.note("Photo downloads: " + queue.size() + " of " + total + " to get");
        progress();
        pump(app);
        return true;
    }

    private static void pump(Context app) {
        while (inFlight < AT_ONCE && !queue.isEmpty() && !stopping) { inFlight++; one(app, queue.poll()); }
        if (inFlight == 0 && (queue.isEmpty() || stopping)) finish(app);
    }

    private static void finished(Context app, JSONObject media, boolean ok) {
        if (ok) { got++; Watcher w = watcher; if (w != null) w.landed(media); } else missed++;
        inFlight--;
        progress();
        pump(app);
    }

    /** One photo: download it if Google still has it, else ask the phone for it and wait for it to come. */
    private static void one(Context app, JSONObject media) {
        JSONObject now = latest(app, media);
        if (MediaCache.file(app, now, false).isFile()) { finished(app, now, true); return; }
        if (MediaCache.hasFull(now)) MediaCache.fetch(app, now, false, true, (file, error) -> {
            if (file != null) { fromGoogle++; finished(app, now, true); } else askPhone(app, now);
        });
        else askPhone(app, now);
    }

    private static void askPhone(Context app, JSONObject media) {
        if (stopping || !PairedService.ready()) { noAnswer++; finished(app, media, false); return; }
        if (PairedService.missingOnPhone(app, media)) { notOnPhone++; finished(app, media, false); return; }
        String before = PairedProtocol.string(media, "mediaID");
        PairedService.requestFullMedia(media, true, (v, error) -> main.post(() -> {
            if (!error.isEmpty()) { refused++; finished(app, media, false); } else waitForPhone(app, media, before, System.currentTimeMillis(), 0);
        }));
    }

    /**
     * The phone said it would send it. Its copy comes as an update to the message, with new download
     * details: download it then. Details that haven't changed are the old ones Google no longer has, so
     * they're only tried again now and then (in case the phone's copy kept them).
     */
    private static void waitForPhone(Context app, JSONObject media, String before, long since, int checks) {
        main.postDelayed(() -> {
            JSONObject now = latest(app, media);
            if (MediaCache.file(app, now, false).isFile()) { fromPhone++; finished(app, now, true); return; }
            boolean changed = MediaCache.hasFull(now) && !PairedProtocol.string(now, "mediaID").equals(before);
            if (changed || (MediaCache.hasFull(now) && checks > 0 && checks % 5 == 0)) {
                MediaCache.fetch(app, now, false, true, (file, error) -> {
                    if (file != null) { fromPhone++; finished(app, now, true); }
                    else if (changed || stopping || System.currentTimeMillis() - since > PHONE_WAIT_MS) { noAnswer++; finished(app, now, false); }
                    else waitForPhone(app, media, before, since, checks + 1);
                });
                return;
            }
            if (stopping || System.currentTimeMillis() - since > PHONE_WAIT_MS) { noAnswer++; finished(app, media, false); return; }
            waitForPhone(app, media, before, since, checks + 1);
        }, CHECK_MS);
    }

    /** The attachment as its message has it now (the phone's copy updates the message). */
    private static PairedStore db;
    static JSONObject latest(Context app, JSONObject media) {
        try {
            if (db == null) db = new PairedStore(app.getApplicationContext());
            JSONObject m = db.message(media.optString("_message"));
            if (m != null) for (JSONObject a : PairedProtocol.media(m)) if (a.optString("_part").equals(media.optString("_part"))) return a;
        } catch (Exception ignored) {}
        return media;
    }

    private static void progress() { Watcher w = watcher; if (w != null) w.progress(); }

    private static void finish(Context app) {
        String id = chat;
        if (id == null) return;
        int g = got, m = missed, t = total;
        chat = null;
        Diagnostics.note("Photo downloads: " + g + " of " + t + " here (" + fromGoogle + " from Google, " + fromPhone + " sent by the phone); " + m + " not got ("
            + refused + " the phone refused, " + noAnswer + " never came, " + notOnPhone + " not on the phone)" + (stopping ? "; stopped" : ""));
        Watcher w = watcher;
        if (w != null && w.showing(id)) w.done(id, g, m);
        else notifyDone(app, id, g, t);
        progress();
    }

    static String summary(int got, int total) {
        return got >= total ? (total == 1 ? "The photo is on your phone" : "All " + total + " photos are on your phone") : got + " of " + total + " photos are on your phone";
    }

    private static void notifyDone(Context app, String id, int got, int total) {
        try {
            NotificationManager nm = app.getSystemService(NotificationManager.class);
            if (nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Photo downloads", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("When downloading a chat's photos is done"); nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(app, PairedActivity.class).putExtra("open", "shared").putExtra("shared_chat", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent tap = PendingIntent.getActivity(app, NOTIFICATION_ID, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            nm.notify(NOTIFICATION_ID, new Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(chatName.isEmpty() ? "Photos downloaded" : "Photos from " + chatName).setContentText(summary(got, total))
                .setContentIntent(tap).setAutoCancel(true).build());
        } catch (Exception e) { Diagnostics.note("Photo downloads: couldn't post the done notification: " + e.getClass().getSimpleName()); }
    }

    private PhotoGrab() {}
}
