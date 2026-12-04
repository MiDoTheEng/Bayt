package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks and prepares a poem with Gemini: full tashkeel, poet + death year (copyright),
 * advertiser-friendliness, a spoken intro, the meaning, and honest YouTube captions.
 */
final class Ai {
    private Ai() {}

    static void prepare(Context c, Poem p) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        String model = Prefs.s(c, Prefs.GEM_TEXT_MODEL);

        JSONArray src = new JSONArray();
        for (Poem.Verse v : p.verses) src.put(new JSONArray().put(v.a).put(v.b));

        String prompt =
            "You are a master of classical Arabic poetry, Arabic grammar (إعراب) and prosody (العروض).\n"
          + "Input verses as a JSON array of [first hemistich, second hemistich] (the second may be empty):\n"
          + src.toString() + "\n"
          + "Poet name given by the user (may be empty): \"" + p.poet.replace("\"", "") + "\"\n\n"
          + "Return ONLY one JSON object with exactly these keys:\n"
          + "\"verses\": the same verses, same count and order, with exactly the same words and letters "
          + "(never add, remove, reorder or replace a word or a letter), but with complete and correct tashkeel "
          + "on every letter, as a skilled reciter would read them, respecting grammar and the meter.\n"
          + "\"poet\": the poet's well-known Arabic name, or \"\" if you are not sure who wrote these verses.\n"
          + "\"poet_death_year_ce\": the year (CE, integer) the poet died; 9999 if the poet is alive; null if unknown or unsure.\n"
          + "\"era\": the literary era in Arabic, e.g. العصر الجاهلي، العصر العباسي، العصر الأندلسي، العصر الحديث; \"\" if unsure.\n"
          + "\"meaning\": a clear explanation of the verses in simple Modern Standard Arabic, 15 to 40 words, fully diacritized, "
          + "written to be spoken aloud. Explain the idea and the imagery; do not just repeat the words. No invented facts.\n"
          + "\"title\": a YouTube Shorts title in Arabic, at most 60 characters, accurate and not clickbait.\n"
          + "\"description\": 2 or 3 short lines in Arabic about what the verses say, ending with a line 'الشاعر: <poet>' if known.\n"
          + "\"hashtags\": 3 to 5 relevant Arabic hashtags, without the # sign and without spaces (use _ instead).\n"
          + "\"ad_safe\": false only if the verses contain explicit sexual content, profanity or vulgar insults, graphic gore, "
          + "or hateful attacks on a religion, ethnicity or group; ordinary love, pride, war, wine imagery in classical style, "
          + "satire without obscenity and elegy are ad-safe (true).\n"
          + "\"ad_issue\": a short reason in Arabic if ad_safe is false, otherwise \"\".\n"
          + "If the input is not Arabic poetry, still return the object, with ad_safe false and the reason in ad_issue.";

        JSONObject req = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
            .put("generationConfig", new JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.3));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        // if the chosen model is overloaded, fall back to other Gemini models
        java.util.LinkedHashSet<String> models = new java.util.LinkedHashSet<>();
        models.add(model);
        models.add("gemini-flash-latest");
        models.add("gemini-flash-lite-latest");
        models.add("gemini-pro-latest");
        String resp = null;
        Exception last = null;
        for (String m : models) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                resp = new String(Net.post(url, h, req.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;

        JSONObject r = new JSONObject(resp);
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no answer. Try again.");
        JSONArray parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            txt.append(part.optString("text", ""));
        }
        String t = txt.toString();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini's answer could not be read. Try again.");
        JSONObject j = new JSONObject(t.substring(a, b + 1));
        apply(p, j);
    }

    static void apply(Poem p, JSONObject j) {
        // Tashkeel: accept a hemistich only if its letters are exactly the original's.
        JSONArray vs = j.optJSONArray("verses");
        p.tashkeelKept = 0;
        if (vs != null && vs.length() == p.verses.size()) {
            for (int i = 0; i < vs.length(); i++) {
                JSONArray v = vs.optJSONArray(i);
                if (v == null) { p.tashkeelKept++; continue; }
                Poem.Verse orig = p.verses.get(i);
                String na = v.optString(0, ""), nb = v.optString(1, "");
                if (Poem.key(na).equals(Poem.key(orig.a))) orig.a = na.trim(); else p.tashkeelKept++;
                if (orig.b.isEmpty() && nb.trim().isEmpty()) continue;
                if (Poem.key(nb).equals(Poem.key(orig.b))) orig.b = nb.trim(); else p.tashkeelKept++;
            }
        } else {
            p.tashkeelKept = p.verses.size() * 2;
        }

        String poet = j.optString("poet", "").trim();
        if (!poet.isEmpty() && !poet.equals("null")) p.poet = poet;
        Object dy = j.opt("poet_death_year_ce");
        p.deathYear = null;
        if (dy instanceof Number) p.deathYear = ((Number) dy).intValue();
        else if (dy instanceof String) {
            try { p.deathYear = Integer.parseInt(((String) dy).replaceAll("[^0-9]", "")); } catch (Exception ignored) { }
        }
        p.era = clean(j.optString("era", ""));
        p.hook = "";   // no intro: the video starts with the poetry
        p.meaning = clean(j.optString("meaning", ""));
        p.title = clean(j.optString("title", ""));
        if (p.title.length() > 100) p.title = p.title.substring(0, 100);
        p.description = clean(j.optString("description", ""));
        List<String> tags = new ArrayList<>();
        JSONArray ht = j.optJSONArray("hashtags");
        if (ht != null) for (int i = 0; i < ht.length() && tags.size() < 5; i++) {
            String x = ht.optString(i, "").replace("#", "").trim().replaceAll("\\s+", "_");
            if (!x.isEmpty()) tags.add(x);
        }
        p.tags = tags;
        p.adSafe = j.optBoolean("ad_safe", true);
        p.adIssue = clean(j.optString("ad_issue", ""));
        p.checked = true;
    }

    private static String clean(String s) {
        if (s == null || s.equals("null")) return "";
        return s.trim();
    }
}
