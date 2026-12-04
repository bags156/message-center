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

    /** What the panel's Missed tab looks back over, and how long a question waits for a reply before it counts. */
    static final long MISSED_DAYS_MS = 7L * 24 * 60 * 60 * 1000, QUESTION_WAIT_MS = 3L * 60 * 60 * 1000;
    /** Why a chat is under Missed: unread; asked you something hours ago; a reminder you set; or read since, but not answered. */
    static final int UNREAD = 0, QUESTION = 1, REMINDER = 2, UNANSWERED = 3;

    /** What's known about a chat to tell whether it was missed. */
    static final class Facts {
        final String id; final boolean unread, quiet, newestIncoming; final long newestAt, dismissedAt, reminderAt, missedAt; final String newestText;
        Facts(String id, boolean unread, boolean quiet, boolean newestIncoming, long newestAt, String newestText, long dismissedAt, long reminderAt) {
            this(id, unread, quiet, newestIncoming, newestAt, newestText, dismissedAt, reminderAt, 0);
        }
        /** missedAt: the newest message's time when it was last under Missed (it stays there once read, until you answer). */
        Facts(String id, boolean unread, boolean quiet, boolean newestIncoming, long newestAt, String newestText, long dismissedAt, long reminderAt, long missedAt) {
            this.id = id; this.unread = unread; this.quiet = quiet; this.newestIncoming = newestIncoming; this.newestAt = newestAt;
            this.newestText = newestText == null ? "" : newestText; this.dismissedAt = dismissedAt; this.reminderAt = reminderAt; this.missedAt = missedAt;
        }
    }
    static final class Missed {
        final String id; final int why; final long at;
        Missed(String id, int why, long at) { this.id = id; this.why = why; this.at = at; }
    }
    /** A message that asks you something: it ends in a question mark, after any emoji (or opens with an inverted one). */
    static boolean question(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("\u00BF")) return true;
        while (!t.isEmpty()) {
            int last = t.codePointBefore(t.length());
            if (last == '?' || last == 0xFF1F) return true;
            if (Character.isLetterOrDigit(last) || last == '.' || last == '!') return false;
            t = t.substring(0, t.length() - Character.charCount(last)).trim();
        }
        return false;
    }
    /**
     * Missed, newest first: a reminder you set that's due; else, from the past week and not muted or
     * snoozed (nor an automated sender, nor a group that isn't talking to you), a chat that's still
     * unread or was and hasn't been answered, or one whose newest message asks you something you
     * haven't answered for a few hours. Replying clears it; dismissing hides it until a newer message comes.
     */
    static java.util.List<Missed> missed(java.util.List<Facts> chats, long now) {
        java.util.List<Missed> out = new java.util.ArrayList<>();
        for (Facts f : chats) {
            if (f.reminderAt > 0 && f.reminderAt <= now) { out.add(new Missed(f.id, REMINDER, f.reminderAt)); continue; }
            if (f.quiet || f.newestAt < now - MISSED_DAYS_MS || f.dismissedAt >= f.newestAt) continue;
            if (f.unread) out.add(new Missed(f.id, UNREAD, f.newestAt));
            // Read since it was under Missed, but not answered: it stays until you reply or dismiss it.
            else if (f.newestIncoming && f.missedAt > 0 && f.missedAt >= f.newestAt) out.add(new Missed(f.id, UNANSWERED, f.newestAt));
            else if (f.newestIncoming && question(f.newestText) && now - f.newestAt >= QUESTION_WAIT_MS) out.add(new Missed(f.id, QUESTION, f.newestAt));
        }
        out.sort((a, b) -> Long.compare(b.at, a.at));
        return out;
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
