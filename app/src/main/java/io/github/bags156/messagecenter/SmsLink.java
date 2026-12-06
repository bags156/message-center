package io.github.bags156.messagecenter;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A texting link: sms:, smsto:, mms: or mmsto: (Contacts' Message button, a "text us" link on a web page),
 * read into the numbers it's for and any words it carries ("sms:+15551234567?body=Running%20late").
 */
final class SmsLink {
    final List<String> numbers; final String body;
    private SmsLink(List<String> numbers, String body) { this.numbers = numbers; this.body = body; }

    static boolean texting(String scheme) {
        if (scheme == null) return false;
        String s = scheme.toLowerCase(java.util.Locale.ROOT);
        return s.equals("sms") || s.equals("smsto") || s.equals("mms") || s.equals("mmsto");
    }
    /** link: the whole URI; extraBody: the sms_body an app may send alongside it (used when the link has none). */
    static SmsLink parse(String link, String extraBody) {
        List<String> numbers = new ArrayList<>(); String body = "";
        if (link != null) {
            int colon = link.indexOf(':');
            String rest = colon < 0 ? "" : link.substring(colon + 1);
            int q = rest.indexOf('?');
            String who = q < 0 ? rest : rest.substring(0, q), query = q < 0 ? "" : rest.substring(q + 1);
            while (who.startsWith("/")) who = who.substring(1);
            for (String part : decode(who).split("[,;]")) {
                String n = part.trim().replaceAll("[^+0-9*#]", "");
                if (n.replace("+", "").length() >= 3 && !numbers.contains(n)) numbers.add(n);
            }
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('='); if (eq <= 0) continue;
                String key = pair.substring(0, eq).toLowerCase(java.util.Locale.ROOT);
                if (key.equals("body") || key.equals("sms_body")) body = decode(pair.substring(eq + 1));
            }
        }
        if (body.isEmpty() && extraBody != null) body = extraBody;
        return new SmsLink(numbers, body.length() > 5000 ? body.substring(0, 5000) : body);
    }
    private static String decode(String s) {
        try { return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8.name()); } catch (Exception e) { return s; }
    }
}
