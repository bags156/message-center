package io.github.bags156.messagecenter;

/** Where the side panel's handle and panel go, and what counts as a swipe in. Pure Java for unit tests. */
final class EdgePanelPlan {
    private EdgePanelPlan() {}
    /** The handle's touch area: narrow (it sits on the edge of whatever app is open) and tall enough to find. */
    static final int TOUCH_DP = 22, HEIGHT_DP = 120;
    /** Percent down the screen, by default about a third (clear of the status bar, in thumb reach). */
    static final int DEFAULT_SPOT = 30;
    static int clampSpot(int spot) { return Math.max(2, Math.min(98, spot)); }

    /** The handle's top, for a spot (percent down), kept clear of the status and navigation bars. */
    static int top(int screenHeight, int safeTop, int safeBottom, int handleHeight, int spot) {
        int want = Math.round(screenHeight * clampSpot(spot) / 100f) - handleHeight / 2;
        return Math.max(safeTop, Math.min(screenHeight - safeBottom - handleHeight, want));
    }
    /** The spot (percent down) for where the handle was dragged to. */
    static int spotFor(int top, int handleHeight, int screenHeight) {
        return clampSpot(screenHeight <= 0 ? DEFAULT_SPOT : Math.round((top + handleHeight / 2f) * 100f / screenHeight));
    }
    /** The panel's top: centred on the handle, kept on screen. */
    static int panelTop(int screenHeight, int minTop, int minBottom, int panelHeight, int centerY) {
        return Math.max(minTop, Math.min(screenHeight - minBottom - panelHeight, centerY - panelHeight / 2));
    }
    /** What a finger on the handle is doing so far: nothing yet, swiping in (open), or dragging it elsewhere (move). */
    static final int NONE = 0, OPEN = 1, MOVE = 2;
    static int drag(boolean right, float dx, float dy, float openAt, float moveAt) {
        if (inward(right, dx, dy, openAt)) return OPEN;
        float in = right ? -dx : dx;
        if (in > 0 && in > Math.abs(dy)) return NONE; // heading in: could still be a swipe
        return Math.hypot(dx, dy) >= moveAt ? MOVE : NONE;
    }

    /** Where the handle ended up after a drag, across the screen: which half it's in, and how far in from that edge. */
    static final class Across {
        final boolean right; final int inset;
        Across(boolean right, int inset) { this.right = right; this.inset = inset; }
    }
    /**
     * Its left side at left: on the side of the screen its middle is on, and flush with that edge when
     * let go within snap of it (otherwise right where it was dropped).
     */
    static Across across(int left, int width, int screenWidth, int snap) {
        left = Math.max(0, Math.min(screenWidth - width, left));
        boolean right = left + width / 2f > screenWidth / 2f;
        int inset = right ? screenWidth - width - left : left;
        return new Across(right, inset <= snap ? 0 : inset);
    }
    /** How far in from its edge, in thousandths of the screen's width (so it stays put when the phone turns). */
    static int insetShare(int inset, int screenWidth) { return screenWidth <= 0 ? 0 : Math.max(0, Math.min(500, Math.round(inset * 1000f / screenWidth))); }
    static int inset(int share, int width, int screenWidth) { return Math.max(0, Math.min(screenWidth - width, Math.round(share * screenWidth / 1000f))); }

    /** The panel opens beside the handle, kept on screen. */
    static int panelInset(int handleInset, int panelWidth, int screenWidth, int margin) {
        return Math.max(margin, Math.min(screenWidth - panelWidth - margin, handleInset));
    }

    /** A swipe in from the edge: far enough away from it, and more sideways than up or down. */
    static boolean inward(boolean right, float dx, float dy, float threshold) {
        float in = right ? -dx : dx;
        return in >= threshold && in > Math.abs(dy);
    }

    /**
     * The faces for the handle, newest first: chats a text arrived in that are still unread, and
     * reminders that are due. Each with when it became due; newest[0] gets the latest of those.
     */
    static java.util.List<String> faces(java.util.Map<String, Long> waiting, java.util.Map<String, Long> reminders, java.util.Set<String> unread, long now, long[] newest) {
        java.util.Map<String, Long> due = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, Long> e : waiting.entrySet()) if (unread.contains(e.getKey())) due.merge(e.getKey(), e.getValue(), Math::max);
        for (java.util.Map.Entry<String, Long> e : reminders.entrySet()) if (e.getValue() <= now) due.merge(e.getKey(), e.getValue(), Math::max);
        java.util.List<String> out = new java.util.ArrayList<>(due.keySet());
        out.sort((a, b) -> Long.compare(due.get(b), due.get(a)));
        long latest = 0; for (long t : due.values()) latest = Math.max(latest, t);
        if (newest != null && newest.length > 0) newest[0] = latest;
        return out;
    }

    /** Which step the faces are at, this long after they came up (or were last touched): 0 new, 1 settled, 2 faded. */
    static int stage(long elapsed, long newMs, long settledMs) {
        if (elapsed < newMs) return 0;
        return elapsed < newMs + settledMs ? 1 : 2;
    }
    /** How long until the next step, or -1 once faded. */
    static long untilNextStage(long elapsed, long newMs, long settledMs) {
        if (elapsed < newMs) return newMs - elapsed;
        if (elapsed < newMs + settledMs) return newMs + settledMs - elapsed;
        return -1;
    }

    /** "This evening" is 6 PM today; from 5:30 PM on, it's 8 AM tomorrow ("tomorrow morning"). */
    static long evening(long now, java.util.TimeZone zone) {
        java.util.Calendar at = java.util.Calendar.getInstance(zone); at.setTimeInMillis(now);
        int minutes = at.get(java.util.Calendar.HOUR_OF_DAY) * 60 + at.get(java.util.Calendar.MINUTE);
        at.set(java.util.Calendar.SECOND, 0); at.set(java.util.Calendar.MILLISECOND, 0); at.set(java.util.Calendar.MINUTE, 0);
        if (minutes < 17 * 60 + 30) { at.set(java.util.Calendar.HOUR_OF_DAY, 18); return at.getTimeInMillis(); }
        at.add(java.util.Calendar.DAY_OF_YEAR, 1); at.set(java.util.Calendar.HOUR_OF_DAY, 8); return at.getTimeInMillis();
    }
    static boolean eveningIsTomorrow(long now, java.util.TimeZone zone) {
        java.util.Calendar at = java.util.Calendar.getInstance(zone); at.setTimeInMillis(now);
        return at.get(java.util.Calendar.HOUR_OF_DAY) * 60 + at.get(java.util.Calendar.MINUTE) >= 17 * 60 + 30;
    }
}
