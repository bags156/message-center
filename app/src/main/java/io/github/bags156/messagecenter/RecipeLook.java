package io.github.bags156.messagecenter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;

/**
 * Looking for recipes in the background: through everything on this phone, or one person's whole
 * conversation (loading the part that isn't here yet from your phone first, as Shared's "Load the whole
 * conversation" does). It isn't tied to a screen, so it carries on when you leave the recipe box or the
 * app, and when it's done it says what it found: on the recipe box if you're looking at it, otherwise in
 * a notification that opens it.
 */
final class RecipeLook {
    /** The recipe box on screen, kept up to date as it goes. */
    interface Watcher { boolean showing(); void changed(); void done(int found); }

    private static final String CHANNEL = "recipes";
    private static final int NOTIFICATION_ID = 0x7ec1;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService worker = CpuUse.one("recipes");

    /** What's being looked through: "" for everything, a chat's ID for one conversation; null when nothing is. */
    static volatile String looking;
    /** Pages of older messages loaded so far (one conversation), and whether it's still loading them. */
    static volatile int pages;
    static volatile boolean loading;
    private static volatile boolean stopping;
    static volatile Watcher watcher;

    static boolean busy(String chat) { String now = looking; return now != null && now.equals(chat == null ? "" : chat); }

    /** Stops loading older messages; what's loaded so far is still looked through. */
    static void stop() { stopping = true; }

    /** Starts looking (everything for a null or empty chat). False if it's already looking at something. */
    static synchronized boolean start(Context context, String chat) {
        if (looking != null) return false;
        Context app = context.getApplicationContext();
        String id = chat == null ? "" : chat;
        looking = id; pages = 0; loading = false; stopping = false;
        changed();
        if (id.isEmpty()) { lookThrough(app, ""); return true; }
        worker.execute(() -> {
            String cursor = cursor(app, id);
            main.post(() -> {
                if (cursor.isEmpty() || !PairedService.ready()) lookThrough(app, id);
                else { loading = true; changed(); nextPage(app, id, cursor); }
            });
        });
        return true;
    }

    private static String cursor(Context app, String id) {
        try (PairedStore store = new PairedStore(app)) { return store.page("messages:" + id, false); } catch (Exception e) { return ""; }
    }

    /** One more page of older messages (recipes in them are kept as they're saved), then the next. */
    private static void nextPage(Context app, String id, String cursor) {
        if (stopping || !PairedService.ready()) { loading = false; lookThrough(app, id); return; }
        PairedService.loadMessages(id, cursor, (value, error) -> {
            if (!error.isEmpty()) { main.post(() -> { loading = false; lookThrough(app, id); }); return; }
            pages++;
            changed();
            worker.execute(() -> {
                String next = cursor(app, id);
                main.postDelayed(() -> { if (next.isEmpty()) { loading = false; lookThrough(app, id); } else nextPage(app, id, next); }, 250);
            });
        });
    }

    private static void lookThrough(Context app, String id) {
        changed();
        worker.execute(() -> {
            int found;
            try (PairedStore store = new PairedStore(app)) { found = RecipeBox.scan(app, store, id.isEmpty() ? null : id); }
            catch (Exception e) { found = -1; Diagnostics.note("Recipe box: looking through messages failed: " + e.getClass().getSimpleName()); }
            int result = found;
            main.post(() -> {
                looking = null; loading = false;
                Watcher w = watcher;
                if (w != null && w.showing()) w.done(result);
                else notifyDone(app, id, result);
                changed();
            });
        });
    }

    private static void changed() { Watcher w = watcher; if (w != null) main.post(w::changed); }

    static String summary(int found) {
        return found < 0 ? "Couldn\u2019t look through your messages" : found == 0 ? "No new recipes found" : found == 1 ? "Found 1 new recipe" : "Found " + found + " new recipes";
    }

    private static void notifyDone(Context app, String chat, int found) {
        try {
            NotificationManager nm = app.getSystemService(NotificationManager.class);
            if (nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Recipe box", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("When looking through your messages for recipes is done"); nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(app, PairedActivity.class).putExtra("open", "recipes").putExtra("recipe_chat", chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent tap = PendingIntent.getActivity(app, NOTIFICATION_ID, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            nm.notify(NOTIFICATION_ID, new Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Recipe box")
                .setContentText(summary(found)).setContentIntent(tap).setAutoCancel(true).build());
        } catch (Exception e) { Diagnostics.note("Recipe box: couldn't post the done notification: " + e.getClass().getSimpleName()); }
    }

    private RecipeLook() {}
}
