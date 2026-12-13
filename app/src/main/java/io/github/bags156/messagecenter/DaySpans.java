package io.github.bags156.messagecenter;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Days a message mentions without a time: "May 21-28", "Kauai May28-30", "June 3 to 10",
 * "May 30 – June 2", "6/3-6/10", "the 21st of May", "Friday, May 21". Each is a whole-day plan for
 * the calendar. What it's for comes from the words around it when they name something
 * ("May 21-28 Big Island" → Big Island; see {@link #labels}).
 */
final class DaySpans {
    private DaySpans() {}

    /** Where in the text, the first and last day (months from 0), and what it's for ("" if the message doesn't say). */
    static final class Span {
        final int start, end, year1, month1, day1, year2, month2, day2;
        String label = "";
        Span(int start, int end, int year1, int month1, int day1, int year2, int month2, int day2) {
            this.start = start; this.end = end; this.year1 = year1; this.month1 = month1; this.day1 = day1;
            this.year2 = year2; this.month2 = month2; this.day2 = day2;
        }
        boolean oneDay() { return year1 == year2 && month1 == month2 && day1 == day2; }
        /** Noon on the first and last day: the middle of the day, so no time zone conversion moves it to another date. */
        long first(TimeZone zone) { return noon(year1, month1, day1, zone); }
        long last(TimeZone zone) { return noon(year2, month2, day2, zone); }
        /** "Fri, May 21", "May 21–28", "May 30 – Jun 2", with the year when it isn't the year of {@code now}. */
        String when(long now, TimeZone zone) {
            Calendar c = Calendar.getInstance(zone); c.setTimeInMillis(now);
            String year = year1 == c.get(Calendar.YEAR) ? "" : ", " + year1;
            if (oneDay()) return format("EEE, MMM d", first(zone), zone) + year;
            if (year1 != year2) return format("MMM d, yyyy", first(zone), zone) + " \u2013 " + format("MMM d, yyyy", last(zone), zone);
            if (month1 == month2) return format("MMM d", first(zone), zone) + "\u2013" + day2 + year;
            return format("MMM d", first(zone), zone) + " \u2013 " + format("MMM d", last(zone), zone) + year;
        }
    }

    private static String format(String pattern, long at, TimeZone zone) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.getDefault()); f.setTimeZone(zone); return f.format(at);
    }
    static long noon(int year, int month, int day, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone); c.clear(); c.set(year, month, day, 12, 0, 0); return c.getTimeInMillis();
    }

    private static final String MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    private static final String ORD = "(?:st|nd|rd|th)?";
    private static final String TO = "\\s*(?:-|\u2013|\u2014|to|through|thru|until|till|til)\\s*";
    private static final String YEAR = "(?:,?\\s*(20\\d\\d))?(?![\\d])";
    private static final String WEEKDAY = "(?:(?:mon|tues?|wed(?:nes)?|thu(?:rs?)?|fri|sat(?:ur)?|sun)(?:day)?\\.?,?\\s+)?";
    /** "May 21", "May 21-28", "May28-30", "May 30 - June 2", "Friday, May 21st, 2027". */
    private static final Pattern MONTH_FIRST = Pattern.compile(
        "(?<![\\w])" + WEEKDAY + MONTH + "\\s*(\\d{1,2})" + ORD + "(?![\\d:])(?:" + TO + "(?:" + MONTH + "\\s*)?(\\d{1,2})" + ORD + "(?![\\d:]))?" + YEAR,
        Pattern.CASE_INSENSITIVE);
    /** "21 May", "21st of May", "21-28 May", "3 to 5 June 2027". */
    private static final Pattern DAY_FIRST = Pattern.compile(
        "(?<![\\w/.:$])(?:the\\s+)?(\\d{1,2})" + ORD + "(?:" + TO + "(\\d{1,2})" + ORD + ")?\\s+(?:of\\s+)?" + MONTH + "(?![a-z])" + YEAR,
        Pattern.CASE_INSENSITIVE);
    /** "6/3", "6/3/27", "6/3-6/10", "6/3 to 10". */
    private static final Pattern NUMERIC = Pattern.compile(
        "(?<![\\w/.$:])(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}|\\d{2}))?(?:" + TO + "(?:(\\d{1,2})/)?(\\d{1,2})(?:/(\\d{4}|\\d{2}))?)?(?![\\w/%]|[.:]\\d)",
        Pattern.CASE_INSENSITIVE);
    /** Words that make a bare "6/3" a date (rather than a fraction or a score), or a lowercase "may" the month. */
    private static final Set<String> DATE_WORDS = new HashSet<>(Arrays.asList("on", "by", "until", "til", "till", "from", "since", "before",
        "after", "starting", "due", "the", "of", "in", "for", "around", "early", "mid", "late", "thru", "through", "next", "this", "date", "dates",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun"));

    /** The days the text mentions, in order, none overlapping a day with a time ("Friday at 6" is SmartText's). */
    static List<Span> find(String text, long now, TimeZone zone) {
        List<Span> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        List<int[]> taken = new ArrayList<>();
        for (SmartText.Hit h : SmartText.dateTimes(text, now, zone)) taken.add(new int[]{h.start, h.end});
        Calendar today = Calendar.getInstance(zone); today.setTimeInMillis(now);
        Matcher m = MONTH_FIRST.matcher(text);
        while (m.find()) {
            String month = m.group(1);
            boolean extra = m.group(4) != null || m.group(5) != null || ordinal(m.group());
            // "you may 2..." isn't May 2nd: a lowercase "may" needs a range, a year, "21st", or a word like "on" before it.
            if (month.equals("may") && !extra && !DATE_WORDS.contains(wordBefore(text, m.start()))) continue;
            int mo1 = month(month), d1 = num(m.group(2));
            int mo2 = m.group(3) != null ? month(m.group(3)) : mo1, d2 = m.group(4) != null ? num(m.group(4)) : d1;
            add(out, taken, text, m.start(), m.end(), mo1, d1, mo2, d2, m.group(3) != null, m.group(5), today, zone);
        }
        m = DAY_FIRST.matcher(text);
        while (m.find()) {
            String month = m.group(3);
            if (month.equals("may")) continue; // "2 may come" — only a capital May after a number
            int d1 = num(m.group(1)), d2 = m.group(2) != null ? num(m.group(2)) : d1, mo = month(month);
            add(out, taken, text, m.start(), m.end(), mo, d1, mo, d2, false, m.group(4), today, zone);
        }
        m = NUMERIC.matcher(text);
        while (m.find()) {
            boolean range = m.group(5) != null, year = m.group(3) != null;
            if (!range && !year && !DATE_WORDS.contains(wordBefore(text, m.start()))) continue; // "1/2 cup", "7/10"
            int mo1 = num(m.group(1)) - 1, d1 = num(m.group(2));
            int mo2 = m.group(4) != null ? num(m.group(4)) - 1 : mo1, d2 = range ? num(m.group(5)) : d1;
            String y = m.group(3) != null ? m.group(3) : m.group(6);
            if (y != null && y.length() == 2) y = "20" + y;
            add(out, taken, text, m.start(), m.end(), mo1, d1, mo2, d2, m.group(4) != null, y, today, zone);
        }
        out.sort((a, b) -> Integer.compare(a.start, b.start));
        labels(text, out);
        return out;
    }

    private static void add(List<Span> out, List<int[]> taken, String text, int start, int end, int mo1, int d1, int mo2, int d2,
                            boolean secondMonth, String year, Calendar today, TimeZone zone) {
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
        for (int[] t : taken) if (start < t[1] && end > t[0]) return;
        if (mo1 < 0 || mo1 > 11 || mo2 < 0 || mo2 > 11) return;
        int y1;
        if (year != null) y1 = Integer.parseInt(year);
        else {
            // The coming one, unless it was within the last three months (then it's the one just past).
            y1 = today.get(Calendar.YEAR);
            Calendar at = Calendar.getInstance(zone); at.clear(); at.set(y1, mo1, 1, 12, 0, 0);
            if (d1 >= 1 && d1 <= at.getActualMaximum(Calendar.DAY_OF_MONTH)) {
                at.set(Calendar.DAY_OF_MONTH, d1);
                if (at.getTimeInMillis() < today.getTimeInMillis() - 90L * 86_400_000L) y1++;
            }
        }
        // "May 28-3": the end is in the next month.
        if (!secondMonth && d2 < d1) mo2 = mo1 + 1;
        int y2 = y1 + (mo2 > 11 ? 1 : mo2 < mo1 ? 1 : 0); mo2 = mo2 % 12;
        if (!valid(y1, mo1, d1, zone) || !valid(y2, mo2, d2, zone)) return;
        long days = (noon(y2, mo2, d2, zone) - noon(y1, mo1, d1, zone)) / 86_400_000L;
        if (days < 0 || days > 92) return;
        for (Span s : out) if (start < s.end && end > s.start) return; // earlier patterns win
        out.add(new Span(start, end, y1, mo1, d1, y2, mo2, d2));
    }

    private static boolean valid(int y, int mo, int d, TimeZone zone) {
        if (d < 1) return false;
        Calendar c = Calendar.getInstance(zone); c.clear(); c.set(y, mo, 1);
        return d <= c.getActualMaximum(Calendar.DAY_OF_MONTH);
    }
    private static boolean ordinal(String s) { return s.matches("(?is).*\\d(st|nd|rd|th)\\b.*"); }
    private static int num(String s) { return Integer.parseInt(s); }
    private static int month(String m) {
        String l = m.toLowerCase(Locale.ROOT);
        String[] names = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};
        for (int i = 0; i < 12; i++) if (l.startsWith(names[i])) return i;
        return -1;
    }
    private static String wordBefore(String text, int at) {
        int e = at; while (e > 0 && !Character.isLetterOrDigit(text.charAt(e - 1))) e--;
        int s = e; while (s > 0 && Character.isLetter(text.charAt(s - 1))) s--;
        return text.substring(s, e).toLowerCase(Locale.ROOT);
    }

    // ---- What each is for ----

    /** Breaks between parts of a message: punctuation, new lines, and joining words ("…Big Island, and Kauai…"). */
    private static final Pattern BREAK = Pattern.compile("[,;:\\n.!?()\\[\\]]+|\\s(?:and|&|then|but|plus|also|or)\\s", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD = Pattern.compile("[\\p{L}][\\p{L}'\u2019\\-]*");
    /** Capitalized words that don't name anything (sentence starts, pronouns, small talk, days and months). */
    private static final Set<String> NOT_NAMES = new HashSet<>(Arrays.asList(
        "i", "i'm", "i'll", "i've", "i'd", "im", "we", "we're", "we'll", "were", "you", "you're", "your", "my", "our", "us", "me", "they", "them",
        "their", "he", "she", "his", "her", "it", "it's", "its", "the", "a", "an", "and", "or", "but", "so", "if", "can", "could", "would",
        "should", "will", "won't", "can't", "what", "when", "where", "why", "how", "who", "which", "is", "are", "was", "be", "been", "do",
        "does", "did", "don't", "have", "has", "had", "let's", "lets", "hey", "hi", "hello", "ok", "okay", "yes", "yeah", "yep", "no", "nope",
        "maybe", "also", "just", "then", "that", "this", "these", "those", "there", "here", "not", "sure", "sounds", "good", "great",
        "thanks", "thank", "please", "dates", "date", "both", "all", "any", "some", "from", "until", "through", "thru", "on", "at", "in",
        "to", "for", "with", "by", "around", "about", "lol", "omg", "haha", "btw", "fyi", "today", "tonight", "tomorrow", "see", "think",
        "probably", "hopefully", "looks", "like", "want", "need", "going", "gonna", "get", "got", "know", "still", "now", "only", "back",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "mon", "tue", "tues", "wed", "thu", "thur", "thurs",
        "fri", "sat", "sun", "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november",
        "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "weekend", "week", "night", "day"));
    /** Small words allowed inside a name: "Trip to Maui", "Dinner at Joe's", "Bay of Islands". */
    private static final Set<String> JOINERS = new HashSet<>(Arrays.asList("of", "the", "at", "to", "in", "de", "la", "del", "da", "du", "von", "van", "on"));

    /**
     * What each dated thing in {@code text} is for: the name next to it in its part of the message
     * ("May 21-28 Big Island" → Big Island; "and Kauai May28-30" → Kauai), or "". A part with several
     * dates pairs each with the words on the same side as the first ("Maui May 1-3 Oahu May 4-6").
     */
    static String[] labelsFor(String text, List<int[]> ranges) {
        String[] out = new String[ranges.size()];
        Arrays.fill(out, "");
        if (text == null || ranges.isEmpty()) return out;
        // Parts of the message, never breaking inside a date ("May 21, 2027").
        List<int[]> parts = new ArrayList<>(); int from = 0;
        Matcher b = BREAK.matcher(text);
        while (b.find()) {
            boolean inside = false; for (int[] r : ranges) if (b.start() < r[1] && b.end() > r[0]) inside = true;
            if (inside) continue;
            parts.add(new int[]{from, b.start()}); from = b.end();
        }
        parts.add(new int[]{from, text.length()});
        for (int[] part : parts) {
            List<Integer> here = new ArrayList<>();
            for (int i = 0; i < ranges.size(); i++) if (ranges.get(i)[0] >= part[0] && ranges.get(i)[1] <= part[1]) here.add(i);
            if (here.isEmpty()) continue;
            if (here.size() == 1) {
                int[] r = ranges.get(here.get(0));
                out[here.get(0)] = name(text, part[0], r[0], r[1], part[1]);
                continue;
            }
            int[] first = ranges.get(here.get(0));
            boolean before = !name(text, part[0], first[0], first[0], first[0]).isEmpty();
            for (int k = 0; k < here.size(); k++) {
                int[] r = ranges.get(here.get(k));
                if (before) { int a = k == 0 ? part[0] : ranges.get(here.get(k - 1))[1]; out[here.get(k)] = name(text, a, r[0], r[0], r[0]); }
                else { int z = k == here.size() - 1 ? part[1] : ranges.get(here.get(k + 1))[0]; out[here.get(k)] = name(text, r[1], r[1], r[1], z); }
            }
        }
        return out;
    }

    private static void labels(String text, List<Span> spans) {
        List<int[]> ranges = new ArrayList<>();
        for (Span s : spans) ranges.add(new int[]{s.start, s.end});
        String[] names = labelsFor(text, ranges);
        for (int i = 0; i < spans.size(); i++) spans.get(i).label = names[i];
    }

    /**
     * The longest run of capitalized words in text[a, dateStart) and text[dateEnd, z): a name like
     * "Big Island". A lone word that starts a sentence ("Want to…") only counts right next to the date
     * ("Dinner Friday at 6", "Kauai May 28").
     */
    private static String name(String text, int a, int dateStart, int dateEnd, int z) {
        String best = ""; int bestWords = 0;
        for (int side = 0; side < 2; side++) {
            int s = side == 0 ? a : dateEnd, e = side == 0 ? dateStart : z;
            if (e <= s) continue;
            Matcher w = WORD.matcher(text); w.region(s, e);
            List<int[]> run = new ArrayList<>(); List<int[]> pendingJoin = new ArrayList<>();
            List<List<int[]>> runs = new ArrayList<>();
            while (w.find()) {
                String word = w.group(), low = word.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
                boolean cap = Character.isUpperCase(word.codePointAt(0)) && !NOT_NAMES.contains(low);
                if (cap) {
                    // Only words with nothing but spaces between them make one name.
                    if (!run.isEmpty() && !text.substring(run.get(run.size() - 1)[1], w.start()).trim().replaceAll("\\s+", " ").isEmpty() && pendingJoin.isEmpty()) {
                        runs.add(run); run = new ArrayList<>();
                    }
                    if (!run.isEmpty()) run.addAll(pendingJoin);
                    pendingJoin.clear(); run.add(new int[]{w.start(), w.end()});
                } else if (!run.isEmpty() && JOINERS.contains(low) && pendingJoin.isEmpty()) {
                    pendingJoin.add(new int[]{w.start(), w.end()});
                } else {
                    if (!run.isEmpty()) runs.add(run);
                    run = new ArrayList<>(); pendingJoin.clear();
                }
            }
            if (!run.isEmpty()) runs.add(run);
            for (List<int[]> r : runs) {
                int rs = r.get(0)[0], re = r.get(r.size() - 1)[1];
                int names = 0; for (int[] x : r) if (Character.isUpperCase(text.codePointAt(x[0]))) names++;
                if (names == 1 && r.size() == 1 && sentenceStart(text, rs)) {
                    boolean next = side == 0 ? text.substring(re, dateStart).trim().replaceAll("[,\\-:\u2013]", "").trim().isEmpty()
                                             : text.substring(dateEnd, rs).trim().replaceAll("[,\\-:\u2013]", "").trim().isEmpty();
                    if (!next) continue;
                }
                String label = text.substring(rs, re).trim();
                if (label.length() > 40 || r.size() > 6) continue;
                if (r.size() > bestWords) { best = label; bestWords = r.size(); }
            }
        }
        return best;
    }

    private static boolean sentenceStart(String text, int at) {
        int i = at - 1;
        while (i >= 0 && Character.isWhitespace(text.charAt(i)) && text.charAt(i) != '\n') i--;
        return i < 0 || ".!?\n".indexOf(text.charAt(i)) >= 0;
    }
}
