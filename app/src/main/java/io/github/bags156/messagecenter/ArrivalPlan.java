package io.github.bags156.messagecenter;

import java.util.Locale;

/**
 * The rules for "Text them when I get there" (see Arrivals, which watches the place). Plain
 * Java, so it's tested without a phone.
 * <ul>
 * <li>A text goes when you arrive (or, if you chose so, when you leave). If you're already
 * there when you set up an arrival text, it waits until you've left and come back, so it doesn't
 * fire on the spot; a leaving text set up somewhere else waits until you've got there.</li>
 * <li>"Just once" ends after sending (or after a day, if it never happens); "Every time" waits
 * for the opposite move before it can send again.</li>
 * <li>Check-in: "if I'm not there by 11 PM, text them…". At that time, unless you've arrived
 * (or are there), the late text goes; the arrival text still goes when you get there.</li>
 * </ul>
 */
final class ArrivalPlan {
    /** How close counts as arrived: a house and its driveway, a small office building. */
    static final float RADIUS_M = 150f;
    /** Bigger circles: "nearby" (a park, a neighborhood) and a whole town or city. */
    static final float NEARBY_M = 1000f, TOWN_M = 5000f;
    /**
     * How big a place found by address search is: a street address is a spot; a town or city (its
     * name is the result) is the whole town, since its point is only the middle of it; anything else
     * (a park, a neighborhood) a bit wider than a spot.
     */
    static float sizeFor(String street, String feature, String locality) {
        if (street != null && !street.trim().isEmpty()) return RADIUS_M;
        boolean town = locality != null && !locality.trim().isEmpty();
        if (town && (feature == null || feature.trim().isEmpty() || feature.trim().equalsIgnoreCase(locality.trim()))) return TOWN_M;
        return NEARBY_M;
    }
    /**
     * Which side of a place a fix puts you: inside (true) when it's within the circle, outside
     * (false) when clearly past it, otherwise as before (null if not known yet). A fix too vague for
     * the place's size says nothing (null), so a rough guess near the edge can't flip it back and forth.
     */
    static Boolean side(double meters, float radius, float accuracy, Boolean before) {
        if (accuracy > Math.max(200f, radius)) return null;
        if (meters <= radius) return Boolean.TRUE;
        if (meters >= radius * 1.3 + accuracy) return Boolean.FALSE;
        return before;
    }
    /**
     * How often the app checks where you are while a text waits, by how far you are from the
     * nearest edge it's waiting for: often when close and on the move, rarely when far or still.
     */
    static long followEvery(double edgeMeters, boolean moving) { return followEvery(edgeMeters, moving, false); }
    /** motionSensor: the phone wakes the app when it starts moving, so while still a rare check is only a backstop. */
    static long followEvery(double edgeMeters, boolean moving, boolean motionSensor) {
        if (!moving) return motionSensor ? 20 * 60_000L : 5 * 60_000L;
        if (edgeMeters <= 2_000) return 30_000L;
        if (edgeMeters <= 10_000) return 60_000L;
        if (edgeMeters <= 40_000) return 3 * 60_000L;
        return 10 * 60_000L;
    }
    /**
     * How often to check while no text is ready to go (each waits for the opposite move first): every
     * 10 minutes on the move, every 30 while still if the motion sensor will say when that ends.
     */
    static long idleEvery(boolean moving, boolean motionSensor) { return !moving && motionSensor ? 30 * 60_000L : 10 * 60_000L; }
    /**
     * GPS-precise only near the edge of a small place while moving. A town-sized one (1 km or more)
     * is told apart well enough by Wi-Fi and cell towers, which cost little.
     */
    static boolean followPrecisely(double edgeMeters, boolean moving, double radius) { return moving && radius < NEARBY_M && edgeMeters <= 3_000; }
    /** On the move: faster than a walk between two fixes, and farther than the two fixes' own blur. */
    static boolean moving(double meters, long millis, double blur) { return millis > 0 && meters > blur && meters / (millis / 1000.0) > 2.0; }
    /** Still: no movement in the fixes for this long (a red light isn't parking). */
    static final long STILL_AFTER_MS = 3 * 60_000L;
    /** The nearest of the three sizes offered. */
    static float snap(double radius) { return radius >= 2500 ? TOWN_M : radius >= 500 ? NEARBY_M : RADIUS_M; }
    static final long ONCE_FOR_MS = 24 * 3_600_000L;
    /** ARMED: the next arrival (or departure) sends. AWAY_FIRST: it waits for the opposite move first. */
    static final String ARMED = "armed", AWAY_FIRST = "away_first";
    /** Text when you get there, or when you leave. */
    static final String ARRIVE = "arrive", LEAVE = "leave";

    /** The distance in meters between two points on the earth (haversine). */
    static double meters(double lat1, double lng1, double lat2, double lng2) {
        double r = 6_371_000, dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Whether you're at the place (a little leeway for location drift); false if unknown (-1). */
    static boolean there(double metersAway, float radius) { return metersAway >= 0 && metersAway <= radius * 1.3; }

    /** Where an arrival text starts: waiting for you to leave if you're there already, else ready. */
    static String startState(double metersAway, float radius) { return startState(metersAway, radius, false); }
    /** For a leaving text: ready if you're there now (or it isn't known), else waiting for you to get there. */
    static String startState(double metersAway, float radius, boolean leave) {
        if (!leave) return there(metersAway, radius) ? AWAY_FIRST : ARMED;
        return metersAway < 0 || there(metersAway, radius) ? ARMED : AWAY_FIRST;
    }

    /** Whether this arrival or departure sends the text. */
    static boolean sends(String state, boolean entering) { return sends(state, entering, false); }
    static boolean sends(String state, boolean entering, boolean leave) { return entering != leave && ARMED.equals(state); }

    /** The state after a move that didn't send: the opposite move gets it ready again. */
    static String after(String state, boolean entering) { return after(state, entering, false); }
    static String after(String state, boolean entering, boolean leave) { return entering == leave ? ARMED : state; }

    /** The next time of day hour:minute from now (later today, or tomorrow). */
    static long deadline(long now, java.util.TimeZone zone, int hour, int minute) {
        java.util.Calendar at = java.util.Calendar.getInstance(zone);
        at.setTimeInMillis(now); at.set(java.util.Calendar.HOUR_OF_DAY, hour); at.set(java.util.Calendar.MINUTE, minute);
        at.set(java.util.Calendar.SECOND, 0); at.set(java.util.Calendar.MILLISECOND, 0);
        if (at.getTimeInMillis() <= now) at.add(java.util.Calendar.DAY_OF_MONTH, 1);
        return at.getTimeInMillis();
    }

    /**
     * How long after the check-in time a late text still goes, if the phone couldn't send it right
     * on time (off, or the app held back): after that, "running late" would be stale news.
     */
    static final long LATE_GRACE_MS = 30 * 60_000L;
    /** At the check-in time: the late text goes unless you've arrived, are there, it already went, or the time is long past. */
    static boolean late(long deadline, long now, long arrivedAt, boolean lateSent, boolean thereNow) {
        return deadline > 0 && now >= deadline - 60_000 && !missed(deadline, now) && arrivedAt <= 0 && !lateSent && !thereNow;
    }
    /** The check-in time went by too long ago to send the late text now. */
    static boolean missed(long deadline, long now) { return deadline > 0 && now > deadline + LATE_GRACE_MS; }
    /** Same chat, same place, same direction (arrive or leave): one replaces the other. */
    static boolean same(org.json.JSONObject a, org.json.JSONObject b) {
        return a.optString("chat").equals(b.optString("chat")) && a.optString("place").equalsIgnoreCase(b.optString("place"))
                && a.optString("on", ARRIVE).equals(b.optString("on", ARRIVE));
    }
    /** Ids of older copies to drop: of each chat, place and direction, only the newest is kept. */
    static java.util.List<String> repeats(java.util.List<org.json.JSONObject> items) {
        java.util.List<String> drop = new java.util.ArrayList<>();
        for (org.json.JSONObject a : items) for (org.json.JSONObject b : items)
            if (a != b && same(a, b) && (b.optLong("created") > a.optLong("created") || b.optLong("created") == a.optLong("created") && items.indexOf(b) > items.indexOf(a))) { drop.add(a.optString("id")); break; }
        return drop;
    }

    /** A check-in keeps watching for the arrival a while after its time (so "made it" still goes). */
    static long expires(long created, boolean everyTime, long deadline) {
        long base = expires(created, everyTime);
        return base == 0 || deadline <= 0 ? base : Math.max(base, deadline + 12 * 3_600_000L);
    }

    /** A one-time text gives up a day after it was set; one for every arrival lasts until you cancel it. */
    static long expires(long created, boolean everyTime) { return everyTime ? 0 : created + ONCE_FOR_MS; }
    static boolean expired(long expires, long now) { return expires > 0 && now >= expires; }

    /** Leaving: "Leaving home now.", "Leaving Work now." */
    static String defaultLeaveText(String place) {
        String p = place == null ? "" : place.trim();
        if (p.isEmpty()) return "Leaving now.";
        return p.toLowerCase(Locale.ROOT).equals("home") ? "Leaving home now." : "Leaving " + p + " now.";
    }

    /** Check-in: "Not home yet, running late." */
    static String defaultLateText(String place) {
        String p = place == null ? "" : place.trim();
        if (p.isEmpty()) return "Not there yet, running late.";
        return p.toLowerCase(Locale.ROOT).equals("home") ? "Not home yet, running late." : "Not at " + p + " yet, running late.";
    }

    /** What it says unless you change it: "Made it home!", "Made it to Work!" */
    static String defaultText(String place) {
        String p = place == null ? "" : place.trim();
        if (p.isEmpty()) return "Made it!";
        return p.toLowerCase(Locale.ROOT).equals("home") ? "Made it home!" : "Made it to " + p + "!";
    }

    private ArrivalPlan() {}
}
