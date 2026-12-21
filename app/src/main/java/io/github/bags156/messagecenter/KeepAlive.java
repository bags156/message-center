package io.github.bags156.messagecenter;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * Brings the side panel and the connection back after Android or the phone's battery manager closes
 * Message Center (swiping it out of Recents, say), so the handle doesn't depend on the app being open.
 * Phones differ in which way back they allow, so there are several, each doing nothing when everything's
 * already running: a moment after the app is swiped away (an alarm), when Android reconnects notification
 * access, and a light check every 30 minutes (a job Android batches with others).
 */
final class KeepAlive {
    private KeepAlive() {}
    static final String RESTART = "io.github.bags156.messagecenter.RESTART";
    static final int JOB = 4207;

    /** The panel (it shows from what's saved here, connected or not), then the connection, whichever isn't running. */
    static void revive(Context context, String why) {
        Context c = context.getApplicationContext();
        if (!new SessionVault(c).exists()) return;
        if (EdgePanel.enabled(c) && !EdgePanel.showing()) EdgePanel.show(c);
        if (PairedService.running() || !c.getSharedPreferences("paired", Context.MODE_PRIVATE).getBoolean("enabled", false)) return;
        try { PairedService.start(c); Diagnostics.note("Came back after being closed (" + why + ")"); }
        catch (RuntimeException e) { Diagnostics.note("Couldn't come back after being closed (" + why + "): " + e.getClass().getSimpleName()); }
    }

    /** Swiped out of Recents: check again in a few seconds, in case the phone closes the app with it. */
    static void soon(Context context) {
        Context c = context.getApplicationContext();
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 4208, new Intent(c, PairedBootReceiver.class).setAction(RESTART),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long at = SystemClock.elapsedRealtime() + 3_000L;
        try { alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi); }
        catch (SecurityException e) { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi); }
    }

    /** The every-30-minutes check (kept across restarts; set once, not reset each time). */
    static void schedule(Context context) {
        Context c = context.getApplicationContext();
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (jobs == null || jobs.getPendingJob(JOB) != null) return;
        try {
            jobs.schedule(new JobInfo.Builder(JOB, new ComponentName(c, KeepAliveJob.class))
                .setPeriodic(30 * 60_000L).setPersisted(true).build());
        } catch (RuntimeException e) { Diagnostics.note("Couldn't set the keep-running check: " + e.getClass().getSimpleName()); }
    }
}
