package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A quiet hourly unread summary. Dismissing it never marks a conversation read. */
public final class HourlyUnread extends BroadcastReceiver {
    static final String OPEN = "io.github.bags156.messagecenter.OPEN_UNREAD";
    static final String CHECK = "io.github.bags156.messagecenter.HOURLY_UNREAD";
    static final String DISMISS = "io.github.bags156.messagecenter.DISMISS_HOURLY_UNREAD";
    static final String EXPIRE = "io.github.bags156.messagecenter.EXPIRE_HOURLY_UNREAD";
    static final String CHANNEL = "hourly-unread";
    private static final int NOTICE = 0x4872, TICK = 0x4873, END = 0x4874;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService reads = Executors.newSingleThreadExecutor();
    private static Context app;
    private static View pill;
    private static TextView label;
    private static BroadcastReceiver screen;
    private static int unread;
    private static final Runnable timeout = () -> { if (app != null) dismiss(app); };

    private static SharedPreferences state(Context c) { return c.getSharedPreferences("hourly-unread", Context.MODE_PRIVATE); }
    static boolean enabled(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE).getBoolean("hourly_unread", false); }
    static boolean overlayAllowed(Context c) { return Settings.canDrawOverlays(c); }
    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("paired", Context.MODE_PRIVATE).edit().putBoolean("hourly_unread", on).apply();
        if (!on) dismiss(c);
        schedule(c);
    }

    /** A single exact alarm, re-armed after each hour, restart, update or clock change. */
    static void schedule(Context context) {
        Context c = context.getApplicationContext();
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        if (!enabled(c) || !new SessionVault(c).exists()) {
            alarms.cancel(tick(c, 0));
            return;
        }
        long at = HourlyUnreadPlan.nextHour(System.currentTimeMillis(), TimeZone.getDefault());
        setAlarm(alarms, at, tick(c, at), true);
    }

    private static PendingIntent tick(Context c, long at) {
        return PendingIntent.getBroadcast(c, TICK, new Intent(c, HourlyUnread.class).setAction(CHECK).putExtra("at", at),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent end(Context c, long slot) {
        return PendingIntent.getBroadcast(c, END, new Intent(c, HourlyUnread.class).setAction(EXPIRE).putExtra("slot", slot),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(AlarmManager alarms, long at, PendingIntent pending, boolean idle) {
        try {
            if (alarms.canScheduleExactAlarms()) {
                if (idle) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
                else alarms.setExact(AlarmManager.RTC_WAKEUP, at, pending);
            } else if (idle) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            else alarms.set(AlarmManager.RTC_WAKEUP, at, pending);
        } catch (SecurityException e) { alarms.set(AlarmManager.RTC_WAKEUP, at, pending); }
    }

    static Intent openIntent(Context c) {
        return new Intent(c, PairedActivity.class).setAction(OPEN).setData(Uri.parse("messagecenter://unread"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private static int count(Context c) {
        ChatSettings settings = new ChatSettings(c);
        PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
        PairedStore store = shared == null ? own : shared;
        try {
            int n = 0;
            for (JSONObject chat : store.chats("", 1)) if (settings.unread(chat)) n++;
            return n;
        } finally { if (own != null) own.close(); }
    }

    /** Refresh counts only; new messages never start a pill outside its hourly window. */
    static void refresh(Context context) {
        Context c = context.getApplicationContext();
        long expires = state(c).getLong("expires", 0);
        if (expires == 0) return;
        reads.execute(() -> {
            int n;
            try { n = count(c); } catch (Exception e) { return; }
            main.post(() -> {
                if (state(c).getLong("expires", 0) != expires) return;
                unread = n; render(c);
            });
        });
    }

    /** Settings preview uses real unread conversations and does not consume the next hourly reminder. */
    static void preview(Context context) {
        Context c = context.getApplicationContext();
        reads.execute(() -> {
            int n;
            try { n = count(c); } catch (Exception e) { return; }
            main.post(() -> { if (n > 0) begin(c, -System.currentTimeMillis(), n, false); });
        });
    }

    private static void begin(Context c, long slot, int n, boolean rememberSlot) {
        if (!enabled(c)) return;
        long expires = System.currentTimeMillis() + HourlyUnreadPlan.VISIBLE_MS;
        SharedPreferences.Editor edit = state(c).edit().putLong("slot", slot).putLong("expires", expires);
        if (rememberSlot) edit.putLong("last_slot", slot);
        edit.apply(); unread = n;
        setAlarm(c.getSystemService(AlarmManager.class), expires, end(c, slot), false);
        watchScreen(c); render(c);
    }

    static void dismiss(Context context) {
        Context c = context.getApplicationContext();
        // Write immediately, so a queued count refresh cannot bring a dismissed pill back.
        state(c).edit().remove("expires").remove("slot").apply();
        c.getSystemService(AlarmManager.class).cancel(end(c, 0));
        Runnable clean = () -> {
            if (state(c).getLong("expires", 0) != 0) return;
            main.removeCallbacks(timeout); detach();
            c.getSystemService(NotificationManager.class).cancel(NOTICE);
            if (screen != null) { try { c.unregisterReceiver(screen); } catch (Exception ignored) {} screen = null; }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) clean.run(); else main.post(clean);
    }

    private static void watchScreen(Context c) {
        app = c;
        if (screen != null) return;
        screen = new BroadcastReceiver() { @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) { detach(); fallback(c); }
            else { if (Intent.ACTION_CONFIGURATION_CHANGED.equals(intent.getAction())) detach(); refresh(c); }
        }};
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT); f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        c.registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
    }

    private static boolean unlocked(Context c) {
        return c.getSystemService(PowerManager.class).isInteractive()
            && !c.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private static String heading(int n) { return n == 0 ? "All caught up" : n + (n == 1 ? " unread conversation" : " unread conversations"); }

    private static boolean notificationsAllowed(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Hourly unread summary", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("A five-minute reminder at the top of each hour when conversations are unread");
            channel.setShowBadge(false); nm.createNotificationChannel(channel);
        }
        return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            && nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    private static void render(Context c) {
        app = c;
        long left = HourlyUnreadPlan.remaining(state(c).getLong("expires", 0), System.currentTimeMillis());
        if (!enabled(c) || left == 0 || !notificationsAllowed(c)) { dismiss(c); return; }
        main.removeCallbacks(timeout); main.postDelayed(timeout, left);
        if (!overlayAllowed(c) || !unlocked(c)) { detach(); fallback(c); return; }
        if (pill == null && !attach(c)) { fallback(c); return; }
        label.setText(heading(unread));
        pill.setContentDescription(heading(unread) + ". Tap to open unread conversations, or swipe to dismiss.");
        c.getSystemService(NotificationManager.class).cancel(NOTICE);
    }

    private static void fallback(Context c) {
        long left = HourlyUnreadPlan.remaining(state(c).getLong("expires", 0), System.currentTimeMillis());
        if (left == 0 || !notificationsAllowed(c)) { dismiss(c); return; }
        PendingIntent tap = PendingIntent.getActivity(c, NOTICE, openIntent(c), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent close = PendingIntent.getBroadcast(c, NOTICE, new Intent(c, HourlyUnread.class).setAction(DISMISS), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(heading(unread)).setContentText("Tap to see unread conversations")
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(tap).setDeleteIntent(close).setAutoCancel(true).setOnlyAlertOnce(true)
            .setTimeoutAfter(left).setShowWhen(false).addAction(new Notification.Action.Builder(null, "Dismiss", close).build()).build();
        c.getSystemService(NotificationManager.class).notify(NOTICE, n);
    }

    private static boolean attach(Context c) {
        LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 14), dp(c, 5), dp(c, 2), dp(c, 5));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xff090b10); bg.setCornerRadius(dp(c, 30));
        bg.setStroke(dp(c, 1), 0xff343946); row.setBackground(bg); row.setElevation(dp(c, 10));
        ImageView icon = new ImageView(c); icon.setImageResource(R.drawable.ic_chat); icon.setColorFilter(0xff8eb8ff);
        row.addView(icon, new LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)));
        LinearLayout copy = new LinearLayout(c); copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(c, 10), 0, dp(c, 3), 0);
        label = new TextView(c); label.setTextColor(Color.WHITE); label.setTextSize(14); label.setTypeface(Typeface.DEFAULT, Typeface.BOLD); label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END); copy.addView(label);
        TextView hint = new TextView(c); hint.setText("Tap to catch up"); hint.setTextColor(0xffaeb8c9); hint.setTextSize(12); copy.addView(hint);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = new ImageView(c); close.setImageResource(R.drawable.ic_close); close.setColorFilter(0xffc8d0dc);
        close.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14)); close.setContentDescription("Dismiss hourly unread reminder");
        close.setBackground(selectable(c)); close.setOnClickListener(v -> dismiss(c));
        row.addView(close, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        row.setOnClickListener(v -> {
            try { c.startActivity(openIntent(c)); dismiss(c); }
            catch (Exception e) { fallback(c); }
        });
        row.setOnTouchListener(new View.OnTouchListener() {
            float x, y;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getRawX(); y = e.getRawY(); }
                if (e.getActionMasked() == MotionEvent.ACTION_UP && (Math.abs(e.getRawX() - x) > dp(c, 56) || e.getRawY() - y < -dp(c, 24))) {
                    dismiss(c); return true;
                }
                return false;
            }
        });
        WindowManager wm = c.getSystemService(WindowManager.class);
        android.view.WindowMetrics metrics = wm.getCurrentWindowMetrics();
        android.graphics.Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout());
        int width = Math.min(dp(c, 324), metrics.getBounds().width() - safe.left - safe.right - dp(c, 24));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, dp(c, 62), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; p.y = safe.top + dp(c, 6);
        p.setTitle("Message Center hourly unread reminder");
        try { wm.addView(row, p); pill = row; return true; }
        catch (RuntimeException e) { label = null; Diagnostics.note("Hourly unread overlay unavailable: " + e.getClass().getSimpleName()); return false; }
    }

    private static android.graphics.drawable.Drawable selectable(Context c) {
        android.util.TypedValue value = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true);
        return value.resourceId == 0 ? null : c.getDrawable(value.resourceId);
    }
    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
    private static void detach() {
        if (pill != null && app != null) try { app.getSystemService(WindowManager.class).removeView(pill); } catch (RuntimeException ignored) {}
        pill = null; label = null;
    }

    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext(); String action = intent.getAction();
        if (DISMISS.equals(action)) { dismiss(c); return; }
        if (EXPIRE.equals(action)) {
            if (state(c).getLong("slot", 0) == intent.getLongExtra("slot", 0)) dismiss(c);
            return;
        }
        if (!CHECK.equals(action)) { dismiss(c); schedule(c); return; }
        long at = intent.getLongExtra("at", 0);
        schedule(c);
        if (!enabled(c)) return;
        PendingResult pending = goAsync();
        reads.execute(() -> {
            try {
                int n = count(c);
                main.post(() -> {
                    try {
                        if (HourlyUnreadPlan.shouldShow(System.currentTimeMillis(), at, state(c).getLong("last_slot", 0), n)) begin(c, at, n, true);
                    } finally { pending.finish(); }
                });
            } catch (Exception e) { Diagnostics.note("Hourly unread check failed: " + e.getClass().getSimpleName()); pending.finish(); }
        });
    }
}
