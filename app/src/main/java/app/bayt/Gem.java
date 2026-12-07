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

    /** @param fast true = use the quick lite model first (for simple picks); false = best model, low thinking */
    static JSONObject json(Context c, String prompt, double temp, boolean fast) throws Exception {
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
                JSONObject gc = new JSONObject().put("responseMimeType", "application/json").put("temperature", temp);
                if (withThinking == 1) gc.put("thinkingConfig", new JSONObject().put("thinkingLevel", level));
                JSONObject req = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
                    .put("generationConfig", gc);
                try {
                    String resp = new String(Net.post("https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent", h,
                            req.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                    return parse(resp);
                } catch (Net.HttpError e) {
                    last = e;
                    if (e.code == 400 && withThinking == 1) continue;   // this model doesn't take the setting: try without it
                    if (Net.busy(e) || e.code == 404 || e.code == 400) break;   // next model
                    throw e;
                }
            }
        }
        throw last == null ? new Exception("Gemini didn't answer. Try again.") : last;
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
