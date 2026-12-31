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
    private static final long PHONE_WAIT_MS = 90_000, CHECK_MS = 4_000;
    private static final Handler main = new Handler(Looper.getMainLooper());

    static volatile String chat;
    static volatile String chatName = "";
    static volatile int total, got, missed;
    private static volatile boolean stopping;
    private static int inFlight;
    private static final ArrayDeque<JSONObject> queue = new ArrayDeque<>();
    static volatile Watcher watcher;

    static boolean busy(String id) { String now = chat; return now != null && now.equals(id); }
    static void stop() { stopping = true; }

    /** Is this photo already on the phone, full size? */
    static boolean here(Context context, JSONObject media) { return MediaCache.file(context, media, false).isFile(); }

    /** Starts downloading these (photos only; ones already here are counted as done). False if it's busy. Main thread. */
    static boolean start(Context context, String id, String name, List<JSONObject> media) {
        if (chat != null) return false;
        Context app = context.getApplicationContext();
        chat = id; chatName = name == null ? "" : name; total = 0; got = 0; missed = 0; stopping = false; inFlight = 0; queue.clear();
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

    /** One photo: download it if Google has it, else ask the phone and wait for it to come. */
    private static void one(Context app, JSONObject media) {
        if (here(app, media)) { finished(app, media, true); return; }
        JSONObject now = latest(app, media);
        if (MediaCache.hasFull(now)) MediaCache.fetch(app, now, false, true, (file, error) -> { if (file != null) finished(app, now, true); else askPhone(app, now); });
        else askPhone(app, now);
    }

    private static void askPhone(Context app, JSONObject media) {
        if (stopping || !PairedService.ready() || PairedService.missingOnPhone(app, media)) { finished(app, media, false); return; }
        PairedService.requestFullMedia(media, true, (v, error) -> main.post(() -> {
            if (!error.isEmpty()) finished(app, media, false); else waitForPhone(app, media, System.currentTimeMillis());
        }));
    }

    /** The phone said it would send it: when its message has the download details, download it. */
    private static void waitForPhone(Context app, JSONObject media, long since) {
        main.postDelayed(() -> {
            if (here(app, media)) { finished(app, media, true); return; }
            JSONObject now = latest(app, media);
            if (MediaCache.hasFull(now)) { MediaCache.fetch(app, now, false, true, (file, error) -> finished(app, now, file != null)); return; }
            if (stopping || System.currentTimeMillis() - since > PHONE_WAIT_MS) { finished(app, media, false); return; }
            waitForPhone(app, media, since);
        }, CHECK_MS);
    }

    /** The attachment as its message has it now (the phone's copy updates the message). */
    private static JSONObject latest(Context app, JSONObject media) {
        try (PairedStore store = new PairedStore(app)) {
            JSONObject m = store.message(media.optString("_message"));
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
        Diagnostics.note("Photo downloads: " + g + " of " + t + " here, " + m + " couldn't be got" + (stopping ? " (stopped)" : ""));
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
