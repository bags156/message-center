package io.github.bags156.messagecenter;

/**
 * When Message Center may close its connection to Google while the screen's off (Settings ›
 * Connection › Rest while the screen's off), so the open connection doesn't keep waking the phone.
 * A Google Messages notification for a new text wakes it again. Plain Java, so it's tested without a phone.
 */
final class RestPlan {
    private RestPlan() {}

    /** Screen off (or the last new text) this long before resting. */
    static final long AFTER_MS = 5 * 60_000L;
    /** Can't rest right now (a text is going out, say): look again after this. */
    static final long LATER_MS = 5 * 60_000L;
    /** While resting, a check on its own this often, in case a text came without a notification. */
    static final long CHECK_MS = 60 * 60_000L;
    /** After such a check finds nothing, back to resting this soon. */
    static final long AFTER_CHECK_MS = 60_000L;
    /** How long the phone is held awake at most while it reconnects. */
    static final long AWAKE_MS = 45_000L;

    /** Why it can't rest now, or "" if it can. */
    static String blocked(boolean on, boolean access, boolean proven, boolean screenOn, boolean ready, boolean car, boolean sending, boolean busy) {
        if (!on) return "off";
        if (!access) return "no notification access";
        if (!proven) return "no Google Messages notification seen yet";
        if (screenOn) return "the screen's on";
        if (!ready) return "not connected";
        if (car) return "in the car";
        if (sending) return "something's being sent";
        if (busy) return "the shared queue or busy auto-reply is on";
        return "";
    }

    /**
     * A text that came while resting with no Google Messages notification since: those notifications
     * can't be counted on as the wake-up. Texts from the last moments before waking don't count.
     */
    static boolean unannounced(long messageAt, long restedFrom, long wokeAt, long lastNotification) {
        return restedFrom > 0 && messageAt > restedFrom && messageAt < wokeAt - 30_000L && lastNotification < messageAt - 5_000L;
    }

    /** Whether a message Google replays after a rest is new to you, though it's marked as old. */
    static boolean cameWhileResting(long messageAt, long restedFrom) { return restedFrom > 0 && messageAt > restedFrom - 60_000L; }
}
