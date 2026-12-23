package io.github.bags156.messagecenter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.LocationManager;

/**
 * Android's proximity alert for a quiet place: you arrived or left. QuietPlaces keeps it, so a text
 * that comes in there is hidden at once instead of after a location fix that indoors may not come.
 */
public final class QuietPlaceAlerts extends BroadcastReceiver {
    static final String FIRE = "io.github.bags156.messagecenter.QUIET_PLACE";

    @Override public void onReceive(Context context, Intent intent) {
        if (!FIRE.equals(intent.getAction())) return;
        String name = intent.getStringExtra("name");
        if (name == null || name.isEmpty()) return;
        boolean entering = intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false);
        QuietPlaces.alerted(context, name, entering);
        Diagnostics.note(entering ? "Arrived at a quiet place" : "Left a quiet place");
    }
}
