package io.github.bags156.messagecenter;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether a message is a recipe, and what to call it. Pure text rules, so they can be tested off the phone.
 *
 * Written out: a few lines with amounts and units ("1.5oz Blood Orange Juice", "2 tbsp butter"), or several
 * amounts plus a cooking step ("shake", "bake"). One passing "a cup of coffee" isn't one. A link: a known
 * recipe site, or a page whose address says recipe.
 */
final class RecipePlan {
    private static final String NUMBER = "(?:\\d+\\s+\\d/\\d|\\d+(?:[.,/]\\d+)?|[\u00bd\u00bc\u00be\u2153\u2154\u215b])";
    private static final String UNIT = "(?:fl\\.?\\s?oz|oz|ounces?|cups?|tbsps?|tbs|tablespoons?|tsps?|teaspoons?|ml|cl|liters?|litres?|grams?|g|kg|lbs?|pounds?"
        + "|dash(?:es)?|pinch(?:es)?|cloves?|slices?|cans?|sticks?|shots?|parts?|qts?|quarts?|pints?|sprigs?|drops?|splash(?:es)?|scoops?|jiggers?|barspoons?|bunch(?:es)?)";
    /** An amount and a unit: "1.5oz", "2 tbsp", "1/2 cup", "1 - 2 dashes". */
    private static final Pattern AMOUNT = Pattern.compile("(?i)(?<![\\p{L}\\d])" + NUMBER + "(?:\\s*-\\s*" + NUMBER + ")?\\s*" + UNIT + "(?![\\p{L}])");
    private static final Pattern STEP = Pattern.compile("(?i)\\b(?:muddle[ds]?|shake|shaken|stir|strain|garnish|bake|preheat|simmer|boil|whisk|mix|combine|chop|dice|saut[e\u00e9]|fry|roast|knead|blend|pour|top with|marinate|season|grill|melt|fold|serve|chill)\\b");
    private static final Pattern DATE_FIRST = Pattern.compile("^\\s*\\d{1,2}[./-]\\d{1,2}(?:[./-]\\d{2,4})?\\s*[-\u2013\u2014:]?\\s*");
    private static final String[] SITES = {"allrecipes.com", "cooking.nytimes.com", "seriouseats.com", "bonappetit.com", "epicurious.com", "food52.com",
        "foodnetwork.com", "tasty.co", "liquor.com", "punchdrink.com", "diffordsguide.com", "bbcgoodfood.com", "budgetbytes.com", "smittenkitchen.com",
        "simplyrecipes.com", "kingarthurbaking.com", "delish.com", "halfbakedharvest.com", "pinchofyum.com", "cookieandkate.com", "minimalistbaker.com",
        "thekitchn.com", "sallysbakingaddiction.com", "recipetineats.com", "loveandlemons.com", "inspiredtaste.net", "skinnytaste.com", "thewoksoflife.com"};

    /** A written-out recipe. */
    static boolean written(String text) {
        if (text == null || text.length() < 20) return false;
        int lines = 0, measured = 0, amounts = 0;
        for (String line : text.split("\\n")) {
            if (line.trim().isEmpty()) continue;
            lines++;
            Matcher m = AMOUNT.matcher(line);
            int here = 0;
            while (m.find()) here++;
            if (here > 0) measured++;
            amounts += here;
        }
        int steps = 0;
        Matcher s = STEP.matcher(text);
        while (s.find()) steps++;
        return (lines >= 3 && measured >= 2) || (amounts >= 3 && steps >= 1) || (lines >= 3 && measured >= 1 && steps >= 2);
    }

    /** A link to a recipe: a recipe site, or an address with "recipe" in its path. */
    static boolean link(String url) {
        if (url == null || url.isEmpty()) return false;
        String u = url.toLowerCase(Locale.ROOT);
        String host = u.replaceFirst("^[a-z]+://", "").replaceFirst("[/?#].*$", "").replaceFirst("^www\\.", "");
        for (String site : SITES) if (host.equals(site) || host.endsWith("." + site)) return true;
        String path = u.replaceFirst("^[a-z]+://[^/]+", "");
        return path.matches(".*/recipes?(?:[/_-].*|$)") || path.matches(".*[/_-]recipe[/_-]?.*");
    }

    /** Is this message a recipe (its words, or a recipe link in it)? */
    static boolean recipe(String text) { return written(text) || link(ChatText.firstUrl(text == null ? "" : text)); }

    /**
     * A name for it from its first line ("“Bloody Basil”" → Bloody Basil, a date in front dropped), or ""
     * when the first line is already an ingredient or reads like a sentence.
     */
    static String title(String text) {
        if (text == null) return "";
        for (String line : text.split("\\n")) {
            String t = DATE_FIRST.matcher(line).replaceFirst("").trim();
            if (t.isEmpty()) continue;
            t = t.replaceAll("^[\\-\u2022*#\\s]+", "").replaceAll("^[\"'\u201c\u201d\u2018\u2019]+|[\"'\u201c\u201d\u2018\u2019:]+$", "").trim();
            if (t.isEmpty() || t.length() > 48 || AMOUNT.matcher(t).find() || ChatText.firstUrl(t).length() > 0) return "";
            if (t.split("\\s+").length > 7 || t.matches(".*[.?!]$")) return "";
            return t;
        }
        return "";
    }

    /** A name from a recipe page's address, before its preview is in: ".../good-old-fashioned-pancakes/" → Good old fashioned pancakes. */
    static String slugTitle(String url) {
        if (url == null) return "";
        String path = url.replaceFirst("^[a-zA-Z]+://[^/]+", "").replaceFirst("[?#].*$", "");
        String[] parts = path.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            String p = parts[i].replaceFirst("\\.(?:html?|php|aspx?)$", "").replaceFirst("^\\d+-", "");
            if (p.replaceAll("[^A-Za-z]", "").length() < 4 || p.matches("(?i)recipes?")) continue;
            String words = p.replaceAll("[-_+]+", " ").replaceAll("\\s+", " ").trim();
            return words.isEmpty() ? "" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
        }
        return "";
    }

    /** The same recipe sent again (maybe with a date in front): compared by its letters and numbers. */
    static String sameKey(String text) {
        if (text == null) return "";
        String t = DATE_FIRST.matcher(text.trim()).replaceFirst("");
        return t.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private RecipePlan() {}
}
