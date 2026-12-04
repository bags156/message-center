package io.github.bags156.messagecenter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A reminder set from the side panel is due: its face goes up on the handle. */
public final class EdgeReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (EdgePanel.showing()) EdgePanel.refresh(c); else EdgePanel.show(c);
        EdgeReminders.schedule(c);
    }
}
