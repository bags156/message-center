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
        boolean shaped = (lines >= 3 && measured >= 2) || (amounts >= 3 && steps >= 1) || (lines >= 3 && measured >= 1 && steps >= 2);
        // A list where most lines have no amount and nothing gets cooked is a shopping list, not a recipe.
        return shaped && !(steps == 0 && measured * 2 < lines);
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

    /** Is this message a recipe (its words, or a recipe link in it)? A reaction quoting one ("Liked “…”") isn't. */
    static boolean recipe(String text) {
        if (text == null || ReactionParser.parse(text) != null) return false;
        return written(text) || link(ChatText.firstUrl(text));
    }

    /**
     * The dish's name a recipe page gives search engines (its schema.org Recipe "name", in the page's
     * ld+json), or "". The most exact name there is: "Sun Dried Tomato Chicken Pasta", not the page title.
     */
    static String recipeName(String html) {
        if (html == null) return "";
        Matcher m = Pattern.compile("(?is)<script[^>]*type\\s*=\\s*[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>").matcher(html);
        while (m.find()) {
            try {
                String name = recipeIn(new org.json.JSONTokener(m.group(1).trim()).nextValue(), 0);
                if (!name.isEmpty()) return ChatText.clean(name).replaceAll("\\s+", " ").trim();
            } catch (Exception ignored) {}
        }
        return "";
    }
    private static String recipeIn(Object node, int depth) {
        if (depth > 6 || node == null) return "";
        if (node instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) node;
            for (int i = 0; i < a.length(); i++) { String n = recipeIn(a.opt(i), depth + 1); if (!n.isEmpty()) return n; }
            return "";
        }
        if (!(node instanceof org.json.JSONObject)) return "";
        org.json.JSONObject o = (org.json.JSONObject) node;
        Object type = o.opt("@type");
        boolean recipe = "Recipe".equals(type);
        if (type instanceof org.json.JSONArray) for (int i = 0; i < ((org.json.JSONArray) type).length(); i++) if ("Recipe".equals(((org.json.JSONArray) type).opt(i))) recipe = true;
        if (recipe && !o.optString("name").trim().isEmpty()) return o.optString("name").trim();
        for (String key : new String[]{"@graph", "mainEntity", "mainEntityOfPage", "itemListElement"}) { String n = recipeIn(o.opt(key), depth + 1); if (!n.isEmpty()) return n; }
        return "";
    }

    /** A page title made into a dish's name: the site's name after " | " or " – " dropped, and a trailing full stop. */
    static String dish(String title) {
        if (title == null) return "";
        String t = title.trim();
        String[] parts = t.split("\\s+[|–—·]\\s+|\\s+-\\s+");
        if (parts.length > 1 && parts[0].trim().length() >= 3) t = parts[0].trim();
        return t.replaceAll("[.!:\\s]+$", "").replaceAll("^[\"“]+|[\"”]+$", "").trim();
    }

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

    private static final Pattern NAMED = Pattern.compile("(?i)^(.{1,40}?\\brecipes?\\b)[\\s:,\\-–—]*(?:is|was|=)?\\s*(.*)$");
    /**
     * What to call a written recipe, and what's left of it for a glance under the name: its own first-line
     * name ("Bloody Basil"); "My V60 recipe" from "My V60 recipe is 20g coffee…"; its first ingredients
     * ("Mexicorn & green chiles") when it starts with one; otherwise its first line.
     */
    static String[] named(String text) {
        if (text == null) return new String[]{"", ""};
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : text.split("\\n")) { String l = line.replaceAll("^[\\s\\-•*]+", "").replaceAll("(?i)https?://\\S+", "").trim(); if (!l.isEmpty()) lines.add(l); }
        if (lines.isEmpty()) return new String[]{"", ""};
        String title = title(text);
        if (!title.isEmpty()) return new String[]{title, String.join("\n", lines.subList(1, lines.size()))};
        String first = DATE_FIRST.matcher(lines.get(0)).replaceFirst("").trim();
        Matcher n = NAMED.matcher(first);
        if (n.matches() && n.group(1).split("\\s+").length <= 6) {
            String name = n.group(1).trim();
            String rest = n.group(2).trim();
            java.util.List<String> more = new java.util.ArrayList<>();
            if (!rest.isEmpty()) more.add(rest);
            more.addAll(lines.subList(1, lines.size()));
            return new String[]{Character.toUpperCase(name.charAt(0)) + name.substring(1), String.join("\n", more)};
        }
        if (AMOUNT.matcher(first).find()) {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (String l : lines) {
                if (!AMOUNT.matcher(l).find()) continue;
                String item = AMOUNT.matcher(l).replaceAll(" ").replaceFirst("(?i)^\\s*(?:of|x)\\s+", "").replaceAll("[(,;].*$", "").replaceAll("[^\\p{L}\\p{N}' &-]", " ").replaceAll("\\s+", " ").trim();
                if (item.length() >= 3) names.add(item);
                if (names.size() == 2) break;
            }
            if (!names.isEmpty()) return new String[]{names.size() == 1 ? names.get(0) : names.get(0) + " & " + names.get(1), String.join("\n", lines)};
        }
        String shown = first.length() > 44 ? first.substring(0, 43).trim() + "…" : first;
        return new String[]{shown, String.join("\n", lines.subList(1, lines.size()))};
    }

    /**
     * The same recipe, sent again or a little changed: the same name, the same link, or most of the same
     * lines. Kept once (the newest).
     */
    static boolean same(String a, String b) {
        if (a == null || b == null) return false;
        String ta = title(a), tb = title(b);
        if (!ta.isEmpty() && ta.equalsIgnoreCase(tb)) return true;
        String ua = ChatText.firstUrl(a), ub = ChatText.firstUrl(b);
        if (!ua.isEmpty() && ua.equals(ub)) return true;
        if (sameKey(a).equals(sameKey(b)) && sameKey(a).length() >= 20) return true;
        java.util.Set<String> la = lineKeys(a), lb = lineKeys(b);
        int small = Math.min(la.size(), lb.size());
        if (small < 3) return false;
        int both = 0;
        for (String l : la) if (lb.contains(l)) both++;
        return both * 10 >= small * 6;
    }
    private static java.util.Set<String> lineKeys(String text) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String line : text.split("\\n")) { String k = DATE_FIRST.matcher(line).replaceFirst("").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); if (k.length() >= 3) out.add(k); }
        return out;
    }

    /** The same recipe sent again (maybe with a date in front): compared by its letters and numbers. */
    static String sameKey(String text) {
        if (text == null) return "";
        String t = DATE_FIRST.matcher(text.trim()).replaceFirst("");
        return t.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private RecipePlan() {}
}
