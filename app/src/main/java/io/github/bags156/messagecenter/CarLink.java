package io.github.bags156.messagecenter;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

/**
 * Whether the phone is connected to Android Auto right now, as Android Auto itself reports it (the
 * status androidx.car.app's CarConnection reads from the car host's provider). Unknown counts as not
 * connected. For checks, connectedForTests overrides it.
 */
final class CarLink {
    private static final Uri HOST = Uri.parse("content://androidx.car.app.connection");
    /** CarConnection.CAR_CONNECTION_STATE; 0 is not connected, 1 a car's own Android (Automotive), 2 Android Auto. */
    static final String STATE = "CarConnectionState";
    static volatile Boolean connectedForTests;

    private static volatile long checkedAt; private static volatile boolean lastAnswer;
    /** Asked often (each notification's privacy), so an answer is reused for a few seconds. */
    static boolean connected(Context c) {
        Boolean forced = connectedForTests; if (forced != null) return forced;
        long now = android.os.SystemClock.elapsedRealtime();
        if (checkedAt != 0 && now - checkedAt < 3000) return lastAnswer;
        boolean answer = ask(c); lastAnswer = answer; checkedAt = now; return answer;
    }
    private static boolean ask(Context c) {
        int provider = provider(c);
        // No answer from Android Auto's status (it can be missing, or refused on a newer Android): the phone's
        // car mode, which Android Auto turns on while it runs, counts too.
        return provider > 0 || (provider < 0 && carMode(c));
    }
    /** Android Auto's own status: 1 connected, 0 not, -1 no answer. */
    private static int provider(Context c) {
        try (Cursor q = c.getContentResolver().query(HOST, new String[]{STATE}, null, null, null)) {
            if (q == null || !q.moveToFirst()) return -1;
            int column = q.getColumnIndex(STATE);
            return column < 0 ? -1 : q.getInt(column) != 0 ? 1 : 0;
        } catch (Exception e) { return -1; }
    }
    private static boolean carMode(Context c) {
        try { android.app.UiModeManager ui = c.getSystemService(android.app.UiModeManager.class); return ui != null && ui.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_CAR; }
        catch (Exception e) { return false; }
    }
    /** For problem reports: what each sign says. */
    static String describe(Context c) {
        int p = provider(c);
        return (ask(c) ? "connected" : "not connected") + " (Android Auto's status: " + (p > 0 ? "connected" : p == 0 ? "not connected" : "no answer") + ", car mode: " + (carMode(c) ? "on" : "off") + ")";
    }

    private CarLink() {}
}
