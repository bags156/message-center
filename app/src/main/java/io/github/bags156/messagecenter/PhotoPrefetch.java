package io.github.bags156.messagecenter;

import org.json.JSONObject;

/**
 * Which arriving photos to start fetching right away, so they're ready when you open the chat
 * instead of starting then. Pure Java for unit tests; PairedService does the fetching.
 */
final class PhotoPrefetch {
    private PhotoPrefetch() {}

    /** Photos sent in the last few days: an old one turning up again (a resync) isn't fetched on its own. */
    static final long RECENT_MS = 3L * 24 * 60 * 60 * 1000;
    /** The same limit the chat uses for showing full photos. */
    static final long MAX_BYTES = 25L << 20;

    /**
     * A photo (still or animated) someone sent you recently, not too big, while "Download full-quality
     * photos" is on and Android's Data Saver isn't holding back a metered connection.
     */
    /** Waits before trying an arriving photo again: 30 seconds, then 2 minutes, then 10. */
    static final long[] RETRY_MS = {30_000, 120_000, 600_000};

    /**
     * How long to wait before trying a photo again after this many earlier tries, or -1 to stop.
     * Asking the phone again waits at least atLeastMs (the time it gets to answer the last ask).
     */
    static long retryAfter(int tries, long atLeastMs) {
        if (tries < 0 || tries >= RETRY_MS.length) return -1;
        return Math.max(RETRY_MS[tries], atLeastMs);
    }

    /**
     * The phone often lets the first ask for a photo go by, then sends it within seconds of a second
     * one: so it's asked again by itself after 10 seconds, 30 seconds, 2 minutes and 10 minutes,
     * then left for a tap (which starts the same round again).
     */
    static final long[] REASK_MS = {10_000, 30_000, 120_000, 600_000};
    static long reaskAfter(int reasks) { return reasks < 0 || reasks >= REASK_MS.length ? -1 : REASK_MS[reasks]; }

    /** A photo in a chat that couldn't load tries again by itself: after 3, 10 and 30 seconds, then waits for a tap. */
    static final long[] TILE_RETRY_MS = {3_000, 10_000, 30_000};
    static long tileRetryAfter(int tries) { return tries < 0 || tries >= TILE_RETRY_MS.length ? -1 : TILE_RETRY_MS[tries]; }
    /** Worth trying again: a dropped signal or a hiccup at Google, not a photo that can never come this way. */
    static boolean retryable(String error) {
        if (error == null) return false;
        String e = error.toLowerCase(java.util.Locale.ROOT);
        return !(e.contains("missing its download details") || e.contains("too large") || e.contains("no room"));
    }

    static boolean wanted(JSONObject message, JSONObject media, long now, boolean fullPhotos, boolean dataSaver) {
        if (!fullPhotos || dataSaver || message == null || media == null) return false;
        if (PairedProtocol.outgoing(message)) return false;
        if (!"image".equals(PairedProtocol.mediaKind(media))) return false;
        if (media.optLong("size") > MAX_BYTES) return false;
        long at = message.optLong("timestamp") / 1000;
        return at <= 0 || now - at <= RECENT_MS;
    }
}
