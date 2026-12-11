package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * Gemini text requests that return JSON. Uses a low "thinking" level so answers come back quickly
 * (the default thinking makes each request take much longer), with model fallbacks when Google is busy.
 */
final class Gem {
    private Gem() {}

    /** What Gemini is doing right now, shown live on the waiting screen. */
    static volatile String step = "";

    /** @param fast true = use the quick lite model first (for simple picks); false = best model, low thinking */
    static JSONObject json(Context c, String prompt, double temp, boolean fast) throws Exception {
        return (JSONObject) call(c, prompt, temp, fast, true, null);
    }

    /** JSON answer about some media (e.g. a recording), sent before the prompt. */
    static JSONObject json(Context c, String prompt, double temp, boolean fast, JSONObject mediaPart) throws Exception {
        return (JSONObject) call(c, prompt, temp, fast, true, mediaPart);
    }

    /** Plain-text answer (no JSON): safest for poetry, where quotes inside verses can break JSON. */
    static String text(Context c, String prompt, double temp, boolean fast) throws Exception {
        return (String) call(c, prompt, temp, fast, false, null);
    }

    /** JSON answer checked against Google Search (for facts like who really said a quote). */
    static JSONObject jsonSearched(Context c, String prompt, double temp) throws Exception {
        String t = (String) call(c, prompt, temp, false, false, null, true);
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini's answer could not be read. Try again.");
        try { return new JSONObject(t.substring(a, b + 1)); }
        catch (org.json.JSONException e) { throw new Exception("Gemini's answer could not be read. Try again."); }
    }

    private static Object call(Context c, String prompt, double temp, boolean fast, boolean asJson, JSONObject media) throws Exception {
        return call(c, prompt, temp, fast, asJson, media, false);
    }

    private static Object call(Context c, String prompt, double temp, boolean fast, boolean asJson, JSONObject media, boolean search) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        LinkedHashSet<String> models = new LinkedHashSet<>();
        if (fast) { models.add("gemini-3.5-flash-lite"); models.add("gemini-flash-lite-latest"); }
        models.add(Prefs.s(c, Prefs.GEM_TEXT_MODEL));
        models.add("gemini-flash-latest");
        models.add("gemini-3.8-flash");
        models.add("gemini-flash-lite-latest");
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        Exception last = null;
        for (String m : models) {
            String level = m.contains("lite") ? "minimal" : "low";
            for (int withThinking = 1; withThinking >= 0; withThinking--) {
                JSONObject gc = new JSONObject().put("temperature", temp);
                if (asJson) gc.put("responseMimeType", "application/json");
                if (withThinking == 1) gc.put("thinkingConfig", new JSONObject().put("thinkingLevel", level));
                JSONObject req = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", media == null ? new JSONArray().put(new JSONObject().put("text", prompt))
                                : new JSONArray().put(media).put(new JSONObject().put("text", prompt)))))
                    .put("generationConfig", gc);
                if (search) req.put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())));
                try {
                // short timeouts and at most one quick retry, then the next model — never long silent waits
                boolean retried = false;
                while (true) {
                    try {
                        step = "Asking Gemini (" + m + ")" + (retried ? " — retrying" : "");
                        String resp = new String(Net.postTimed("https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent", h,
                                req.toString().getBytes(StandardCharsets.UTF_8), 15000, 60000), StandardCharsets.UTF_8);
                        step = "";
                        if (!asJson) return plain(resp);
                        try {
                            return parse(resp);
                        } catch (org.json.JSONException bad) {   // this model wrote broken JSON: ask the next model
                            last = new Exception("Gemini's answer could not be read. Try again.");
                            throw new java.io.IOException("bad json");
                        }
                    } catch (Net.HttpError e) {
                        last = e;
                        if ((e.code == 503 || e.code == 500 || e.code == 502 || e.code == 504) && !retried) {
                            retried = true;
                            Thread.sleep(1500);
                            continue;
                        }
                        throw e;
                    } catch (java.io.IOException e) {   // timeout or dropped connection
                        last = e;
                        if (!retried) { retried = true; continue; }
                        throw e;
                    }
                }
                } catch (Net.HttpError e) {
                    if (e.code == 400 && withThinking == 1) continue;   // this model doesn't take the setting: try without it
                    if (e.code == 429 || e.code == 404 || e.code == 400 || Net.busy(e)) break;   // next model
                    throw e;
                } catch (java.io.IOException e) {
                    break;   // this model keeps timing out: next model
                }
            }
        }
        step = "";
        if (last instanceof Net.HttpError && ((Net.HttpError) last).code == 429)
            throw new Exception("Your Gemini free quota is used up for now (too many requests). Wait a few minutes, or check your limits at aistudio.google.com.");
        if (last != null && "bad json".equals(last.getMessage())) throw new Exception("Gemini's answer could not be read. Try again.");
        throw last == null ? new Exception("Gemini didn't answer. Try again.") : last;
    }

    private static String plain(String resp) throws Exception {
        JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no answer. Try again.");
        JSONArray parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (!part.optBoolean("thought", false)) txt.append(part.optString("text", ""));
        }
        return txt.toString();
    }

    private static JSONObject parse(String resp) throws Exception {
        JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no answer. Try again.");
        JSONArray parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (!part.optBoolean("thought", false)) txt.append(part.optString("text", ""));
        }
        String t = txt.toString();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini's answer could not be read. Try again.");
        return new JSONObject(t.substring(a, b + 1));
    }
}
