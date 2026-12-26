package io.github.bags156.messagecenter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public final class PairedBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent) {
        // A moment after the app was swiped away (KeepAlive): the panel and connection, if they were closed with it.
        if(KeepAlive.RESTART.equals(intent.getAction())){KeepAlive.revive(context,"swiped away");return;}
        if(Rest.CHECK.equals(intent.getAction())){if(PairedService.running())PairedService.wakeFromRest("hourly check");else KeepAlive.revive(context,"hourly check");return;}
        if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))KeepAlive.schedule(context);
        // Alarms for scheduled messages don't survive a restart or an app update; set them again.
        if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())){Scheduled.rearmAll(context);Reminders.rearmAll(context);Nudges.reschedule(context);Arrivals.registerAll(context);QuietPlaces.watchAll(context);EdgeReminders.schedule(context);}
        if((Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))
            && context.getSharedPreferences("paired",Context.MODE_PRIVATE).getBoolean("enabled",false) && new SessionVault(context).exists()) {
            try{PairedService.start(context);}catch(RuntimeException ignored){/* User can reopen app if OEM blocks startup. */}
        }
    }
}
