package io.github.bags156.messagecenter;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Forgiving search. Every word you type has to be found, in any order: by its start ("hawai" finds
 * Hawaii), its plain form ("dates" finds date, "booking" finds booked) or with one slip of the finger
 * ("hawaai"). Capitals, accents and punctuation don't matter. "Quoted words" have to be found as
 * written. Some words also stand for a kind of thing: "dates" finds messages that mention a date as
 * well as ones with the word, "links" ones with a link, "photos" ones with a photo, and so on.
 */
final class SearchMatch {
    /** The words to find (folded), and the quoted phrases (folded, as written). */
    final List<String> words = new ArrayList<>(), phrases = new ArrayList<>();

    /** How many things there are to find: each word and each phrase. */
    int terms() { return words.size() + phrases.size(); }
    boolean anyKinds() { for (String w : words) if (kind(w) != null) return true; return false; }
    boolean onlyKinds() { if (!phrases.isEmpty() || words.isEmpty()) return false; for (String w : words) if (kind(w) == null) return false; return true; }

    static SearchMatch of(String text) {
        SearchMatch q = new SearchMatch();
        if (text == null) return q;
        Matcher m = Pattern.compile("\"([^\"]+)\"|\\S+").matcher(text.replace('“', '"').replace('”', '"'));
        while (m.find()) {
            if (m.group(1) != null) { String p = String.join(" ", split(fold(m.group(1)))); if (!p.isEmpty()) q.phrases.add(p); }
            else for (String w : split(fold(m.group()))) if (w.length() >= 2 || Character.isDigit(w.charAt(0))) q.words.add(w);
        }
        return q;
    }

    /**
     * Narrowing for the database (a plain text match on stored messages): the start of each word,
     * short enough to allow a slip near its end, and each phrase. A message has to contain one of them.
     */
    List<String> fragments() {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String w : words) { String s = stem(w); out.add(s.length() > 4 ? s.substring(0, 4) : s); }
        out.addAll(phrases);
        return new ArrayList<>(out);
    }

    /** Lowercase, accents off, apostrophes dropped ("don't" → dont), other punctuation to spaces. */
    static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace("'", "").replace("’", "").replaceAll("[^\\p{L}\\p{N}]+", " ");
    }
    static List<String> split(String folded) {
        List<String> out = new ArrayList<>();
        for (String w : folded.split(" ")) if (!w.isEmpty()) out.add(w);
        return out;
    }

    /** A word's plain form: plurals and -ing / -ed off ("dates" → date, "addresses" → address, "booking" → book). */
    static String stem(String w) {
        String s = w;
        if (s.length() > 4 && s.endsWith("ies")) s = s.substring(0, s.length() - 3) + "y";
        else if (s.length() > 4 && (s.endsWith("sses") || s.endsWith("xes") || s.endsWith("zes") || s.endsWith("ches") || s.endsWith("shes"))) s = s.substring(0, s.length() - 2);
        else if (s.length() > 3 && s.endsWith("s") && !s.endsWith("ss") && !s.endsWith("us")) s = s.substring(0, s.length() - 1);
        if (s.length() > 5 && s.endsWith("ing")) s = s.substring(0, s.length() - 3);
        else if (s.length() > 4 && s.endsWith("ed")) s = s.substring(0, s.length() - 2);
        return s;
    }

    /** The kind of thing a word also stands for, or null: "dates" → date, "pics" → photo. */
    static String kind(String w) {
        switch (stem(w)) {
            case "date": return "date";
            case "time": return "time";
            case "link": case "url": return "link";
            case "photo": case "pic": case "picture": case "image": return "photo";
            case "video": return "video";
            case "address": return "address";
            case "number": case "phone": return "number";
            case "code": return "code";
            case "price": case "cost": return "money";
            case "email": return "email";
            default: return null;
        }
    }

    /** Whether a typed word is found as this word of a message (start, plain form, or one slip). */
    static boolean wordMatches(String typed, String word) {
        if (word.startsWith(typed)) return true;
        if (Character.isDigit(typed.charAt(0))) return false; // numbers: as typed
        String a = stem(typed), b = stem(word);
        if (a.equals(b)) return true;
        if (a.length() >= 4 && word.startsWith(a)) return true;
        if (typed.length() >= 5) {
            if (oneSlip(typed, word)) return true;
            if (word.length() > typed.length() && oneSlip(typed, word.substring(0, typed.length()))) return true; // still typing a long word
        }
        return false;
    }

    /** At most one letter wrong, missing, extra, or two swapped. */
    static boolean oneSlip(String a, String b) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        int i = 0; while (i < la && i < lb && a.charAt(i) == b.charAt(i)) i++;
        if (i == la && i == lb) return true;
        if (la == lb) {
            if (a.substring(i + 1).equals(b.substring(i + 1))) return true; // one wrong
            return i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i) && a.substring(i + 2).equals(b.substring(i + 2)); // two swapped
        }
        return la > lb ? a.substring(i + 1).equals(b.substring(i)) : a.substring(i).equals(b.substring(i + 1));
    }

    /**
     * How many of the things to find this text has: each word found in it (or, for a word like
     * "dates", a kind of thing it has), and each phrase found as written.
     */
    int score(String text, Set<String> kinds) {
        List<String> found = split(fold(text));
        int n = 0;
        for (String w : words) {
            boolean hit = false;
            for (String f : found) if (wordMatches(w, f)) { hit = true; break; }
            if (!hit && kinds != null) { String k = kind(w); hit = k != null && kinds.contains(k); }
            if (hit) n++;
        }
        if (!phrases.isEmpty()) { String joined = " " + String.join(" ", found) + " "; for (String p : phrases) if (joined.contains(" " + p + " ") || joined.contains(" " + p)) n++; }
        return n;
    }

    /**
     * A chat's name (and latest words): every word found there. A word like "dates" can be left out
     * when the others are found, so "hawaii dates" still lists the Hawaii chat.
     */
    boolean chatMatches(String text) {
        if (terms() == 0) return true;
        List<String> found = split(fold(text));
        int plain = 0, literal = 0;
        for (String w : words) {
            boolean hit = false;
            for (String f : found) if (wordMatches(w, f)) { hit = true; break; }
            if (hit) { literal++; if (kind(w) == null) plain++; }
            else if (kind(w) == null) return false;
        }
        if (!phrases.isEmpty()) { String joined = " " + String.join(" ", found) + " "; for (String p : phrases) if (!joined.contains(" " + p)) return false; }
        return plain > 0 || literal > 0 || !phrases.isEmpty();
    }

    private static final Pattern MONTH_DAY = Pattern.compile("(?i)\\b(jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sep(t(ember)?)?|oct(ober)?|nov(ember)?|dec(ember)?)\\.?\\s+\\d{1,2}(st|nd|rd|th)?\\b|\\b\\d{1,2}(st|nd|rd|th)?\\s+(of\\s+)?(jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sep(t(ember)?)?|oct(ober)?|nov(ember)?|dec(ember)?)\\b|\\b\\d{1,2}/\\d{1,2}(/\\d{2,4})?\\b");
    private static final Pattern CLOCK = Pattern.compile("(?i)\\b\\d{1,2}(:\\d{2})?\\s?(am|pm|a\\.m\\.|p\\.m\\.)|\\b\\d{1,2}:\\d{2}\\b|\\b(noon|midnight)\\b");
    private static final Pattern PHONE = Pattern.compile("(\\+?1[\\s.-]?)?\\(?\\d{3}\\)?[\\s.-]?\\d{3}[\\s.-]?\\d{4}");
    private static final Pattern MONEY = Pattern.compile("[$€£]\\s?\\d|\\b\\d+(\\.\\d{2})?\\s?(dollars|bucks|usd)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");

    /** The kinds of thing a message's words have: a date, a time, a link, an address, a phone number, a code, a price, an email. */
    static Set<String> kindsOf(String text, long now, TimeZone zone) {
        Set<String> out = new HashSet<>();
        if (text == null || text.isEmpty()) return out;
        if (MONTH_DAY.matcher(text).find() || !SmartText.dateTimes(text, now, zone).isEmpty() || !DaySpans.find(text, now, zone).isEmpty()) out.add("date");
        if (CLOCK.matcher(text).find()) out.add("time");
        if (!ChatText.urls(text).isEmpty()) out.add("link");
        if (!ChatText.addresses(text).isEmpty()) out.add("address");
        if (PHONE.matcher(text).find()) out.add("number");
        if (!ChatText.oneTimeCode(text).isEmpty()) out.add("code");
        if (MONEY.matcher(text).find()) out.add("money");
        if (EMAIL.matcher(text).find()) out.add("email");
        return out;
    }
}
