package io.github.bags156.messagecenter;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Recipes people sent you, kept on this phone (with a copy of each message, so a recipe stays even if
 * that part of the chat isn't loaded). They're found by RecipePlan as messages arrive, and once in the
 * history already here; you can also add any message, or take one out. Taking one out is remembered,
 * so it isn't found again. The same recipe sent again by the same chat keeps only the newest copy.
 */
final class RecipeBox {
    private static final String SCANNED = "scanned_v1";
    /** Bits of text a recipe (or recipe link) has at least one of: a rough cut before RecipePlan decides. */
    private static final List<String> HINTS = Arrays.asList("oz", "cup", "tbsp", "tsp", "tablespoon", "teaspoon", "ounce", "dash", "pinch", "gram", "lbs",
        "recipe", "seriouseats", "bonappetit", "epicurious", "food52", "foodnetwork", "tasty.co", "liquor.com", "punchdrink", "diffordsguide", "bbcgoodfood",
        "budgetbytes", "smittenkitchen", "kingarthurbaking", "delish", "halfbakedharvest", "pinchofyum", "cookieandkate", "thekitchn", "sallysbaking", "thewoksoflife");

    private final SharedPreferences prefs, removed;

    RecipeBox(Context context) {
        prefs = context.getSharedPreferences("recipes", Context.MODE_PRIVATE);
        removed = context.getSharedPreferences("recipes_removed", Context.MODE_PRIVATE);
    }

    boolean has(String messageID) { return messageID != null && !messageID.isEmpty() && prefs.contains(messageID); }

    /**
     * Keeps a recipe. {@code byHand}: you added it, which also undoes an earlier removal. Found ones skip
     * messages you took out, and older copies of a recipe already kept. True if it was added.
     */
    synchronized boolean save(JSONObject message, boolean byHand) {
        String id = message.optString("messageID");
        if (id.isEmpty() || (!byHand && (has(id) || removed.contains(id)))) return false;
        String text = PairedProtocol.text(message), chat = message.optString("conversationID"), key = RecipePlan.sameKey(text);
        long time = PairedProtocol.time(message);
        SharedPreferences.Editor edit = prefs.edit();
        for (JSONObject e : entries()) {
            JSONObject m = e.optJSONObject("message");
            if (m == null || id.equals(m.optString("messageID")) || !chat.equals(m.optString("conversationID")) || !RecipePlan.same(text, PairedProtocol.text(m))) continue;
            if (PairedProtocol.time(m) >= time && !byHand) return false;
            edit.remove(m.optString("messageID"));
        }
        JSONObject entry = new JSONObject();
        try { entry.put("message", message).put("key", key).put("saved", System.currentTimeMillis()).put("byHand", byHand); } catch (Exception ignored) {}
        edit.putString(id, entry.toString()).apply();
        if (byHand) removed.edit().remove(id).apply();
        return true;
    }

    /**
     * Keeps the box tidy as the rules improve: older copies of the same recipe (sent again, or a little
     * changed) come out, and so do found ones that don't look like recipes any more. Ones you added stay.
     * How many came out.
     */
    synchronized int tidy() {
        List<JSONObject> list = entries();
        list.sort((a, b) -> Long.compare(PairedProtocol.time(b.optJSONObject("message")), PairedProtocol.time(a.optJSONObject("message"))));
        java.util.Set<String> out = new java.util.HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            JSONObject m = list.get(i).optJSONObject("message");
            if (m == null || out.contains(m.optString("messageID"))) continue;
            String text = PairedProtocol.text(m);
            if (!list.get(i).optBoolean("byHand") && !RecipePlan.recipe(text)) { out.add(m.optString("messageID")); continue; }
            for (int j = i + 1; j < list.size(); j++) {
                JSONObject o = list.get(j).optJSONObject("message");
                if (o != null && !list.get(j).optBoolean("byHand") && m.optString("conversationID").equals(o.optString("conversationID")) && RecipePlan.same(text, PairedProtocol.text(o))) out.add(o.optString("messageID"));
            }
        }
        if (!out.isEmpty()) { SharedPreferences.Editor edit = prefs.edit(); for (String id : out) edit.remove(id); edit.apply(); }
        return out.size();
    }

    /** A kept recipe's own record ("dish" once its page was read), or null. */
    JSONObject entry(String messageID) {
        String raw = prefs.getString(messageID, null);
        try { return raw == null ? null : new JSONObject(raw); } catch (Exception e) { return null; }
    }

    /** The dish's name read from a recipe link's page ("" if it had none), kept so it's read once. */
    synchronized void setDish(String messageID, String dish) {
        JSONObject e = entry(messageID);
        if (e == null) return;
        try { e.put("dish", dish == null ? "" : dish).put("dishRead", true); } catch (Exception ignored) {}
        prefs.edit().putString(messageID, e.toString()).apply();
    }

    /** Takes it out, and remembers that, so it isn't found and added again. */
    synchronized void remove(String messageID) {
        prefs.edit().remove(messageID).apply();
        removed.edit().putBoolean(messageID, true).apply();
    }

    /** The kept messages, newest first. */
    List<JSONObject> all() {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject e : entries()) { JSONObject m = e.optJSONObject("message"); if (m != null) out.add(m); }
        out.sort((a, b) -> Long.compare(PairedProtocol.time(b), PairedProtocol.time(a)));
        return out;
    }

    int count() { return prefs.getAll().size(); }

    int count(String chat) { int n = 0; for (JSONObject m : all()) if (chat.equals(m.optString("conversationID"))) n++; return n; }

    private List<JSONObject> entries() {
        List<JSONObject> out = new ArrayList<>();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            try { out.add(new JSONObject(String.valueOf(e.getValue()))); } catch (Exception ignored) {}
        }
        return out;
    }

    /** A message that just came in: kept if someone sent you a recipe. */
    static void arrived(Context context, JSONObject message) {
        if (PairedProtocol.outgoing(message) || !RecipePlan.recipe(PairedProtocol.text(message))) return;
        new RecipeBox(context).save(message, false);
    }

    /** Once: the recipes already in the history on this phone, so the box doesn't start empty. Off the main thread. */
    static void scanOnce(Context context, PairedStore store) {
        SharedPreferences meta = context.getSharedPreferences("recipes_meta", Context.MODE_PRIVATE);
        if (meta.getBoolean(SCANNED, false)) return;
        scan(context, store, null);
        meta.edit().putBoolean(SCANNED, true).apply();
    }

    /**
     * Looks through the history on this phone (one chat's, or all of it) and keeps the recipes it hasn't
     * yet; ones you removed stay out. How many it added. Off the main thread.
     */
    static int scan(Context context, PairedStore store, String onlyChat) {
        RecipeBox box = new RecipeBox(context);
        box.tidy();
        int[] found = {0};
        store.eachMatching(HINTS, m -> {
            if ((onlyChat == null || onlyChat.equals(m.optString("conversationID"))) && !PairedProtocol.outgoing(m)
                && RecipePlan.recipe(PairedProtocol.text(m)) && box.save(m, false)) found[0]++;
            return true;
        });
        Diagnostics.note("Recipe box: looked through " + (onlyChat == null ? "the history here" : "one conversation") + ", " + found[0] + " found");
        return found[0];
    }
}
