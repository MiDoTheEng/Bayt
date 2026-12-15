package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Arabic quotes ("مقولات") by famous Arabs of every era. A built-in library of well-documented sayings and verses gives
 * them instantly; Gemini is only asked (once, quickly) for a topic the library doesn't cover. The video is just the quote
 * over a photo: no voice.
 */
final class Quotes {
    static final class Cand {
        String quote = "", person = "", era = "", source = "";
        String portraitQ = "", eraQ = "", themeQ = "";   // English search words for the photos (as in Reel)
        String tags = "";
    }

    private Quotes() {}

    // ------------------------------------------------------------------ the built-in library (instant, free, checked)

    private static List<Cand> library;

    private static synchronized List<Cand> library(Context c) {
        if (library != null) return library;
        List<Cand> out = new ArrayList<>();
        try (java.io.InputStream in = c.getAssets().open("quotes_ar.json")) {
            JSONArray a = new JSONArray(new String(Net.readAll(in), java.nio.charset.StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Cand q = new Cand();
                q.quote = o.optString("q");
                q.person = o.optString("p");
                q.era = o.optString("era");
                q.source = o.optString("src");
                q.themeQ = o.optString("th", "calm desert sunset");
                q.eraQ = o.optString("eq");
                q.portraitQ = o.optString("pq");
                JSONArray t = o.optJSONArray("tags");
                StringBuilder tags = new StringBuilder();
                if (t != null) for (int k = 0; k < t.length(); k++) tags.append(' ').append(t.optString(k));
                q.tags = tags.toString();
                out.add(q);
            }
        } catch (Exception ignored) { }
        library = out;
        return out;
    }

    /** Letters only: no tashkeel, one form of alef, so "الشافعى" finds "الإمام الشافعي". */
    static String norm(String s) {
        return s.replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "").replaceAll("[إأآ]", "ا").replace('ى', 'ي').replace('ة', 'ه').trim();
    }

    private static boolean used(String usedList, Cand q) {
        return usedList.contains(q.person + ": " + q.quote);
    }

    /**
     * 3 quotes, fast. With no topic they come straight from the built-in library (instant, no internet, no quota). With a
     * topic or a name, the library is searched first; only if it has fewer than 3, Gemini is asked once, quickly, for the rest.
     */
    static List<Cand> find(Context c, String topic) throws Exception {
        String usedList = Prefs.s(c, Prefs.QT_USED, "");
        List<Cand> lib = new ArrayList<>(library(c));
        java.util.Collections.shuffle(lib);
        List<Cand> out = new ArrayList<>();
        java.util.Set<String> people = new java.util.HashSet<>();
        String t = topic == null ? "" : norm(topic);
        for (int pass = 0; pass < 2 && out.size() < 3; pass++) {   // pass 1: unused only; pass 2: allow used ones again
            for (Cand q : lib) {
                if (out.size() >= 3) break;
                if (out.contains(q) || (pass == 0 && used(usedList, q))) continue;
                if (!t.isEmpty()) {
                    String hay = norm(q.person + " " + q.tags + " " + q.quote + " " + q.era);
                    boolean hit = false;
                    for (String w : t.split("\\s+")) if (w.length() >= 2 && hay.contains(w)) { hit = true; break; }
                    if (!hit) continue;
                } else if (people.contains(q.person)) continue;          // no topic: 3 different people
                out.add(q);
                people.add(q.person);
            }
            if (!t.isEmpty() && !out.isEmpty()) break;   // a topic: don't repeat used ones just to fill up
        }
        if (out.size() >= 3 || t.isEmpty()) {
            if (out.isEmpty()) throw new Exception("No quotes left in the library.");
            return out;
        }
        if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) {
            if (!out.isEmpty()) return out;
            throw new Exception("No quote about “" + topic + "” in the built-in library. Add your Gemini key in Settings to search more.");
        }
        try {
            out.addAll(ask(c, topic, 3 - out.size(), usedList));
        } catch (Exception e) {
            if (out.isEmpty()) throw new Exception("Couldn't get quotes about “" + topic + "” right now (" + e.getMessage()
                    + "). Leave the box empty for instant quotes from the library.");
        }
        return out;
    }

    /** One quick Gemini call (fast model, JSON, no web search — that was the slow, error-prone part). */
    private static List<Cand> ask(Context c, String topic, int n, String usedList) throws Exception {
        StringBuilder pr = new StringBuilder();
        pr.append("Give exactly ").append(n).append(" famous, well-documented Arabic quotes about or by: ").append(topic.trim())
          .append(". If it is a person, all are by that person; otherwise by different famous Arabs from different eras. ")
          .append("Only quotes you are sure were really said or written by that person, originally in Arabic, in their exact ")
          .append("well-known wording (5–30 words; for poetry one verse with the halves separated by ' … '). No Quran verses or ")
          .append("hadith. Nothing hateful, sexual, violent or politically divisive.\n");
        String[] last = usedList.split("\n");
        if (usedList.length() > 0) {
            pr.append("Not these:\n");
            for (int i = Math.max(0, last.length - 12); i < last.length; i++) pr.append(last[i]).append('\n');
        }
        pr.append("JSON only: {\"quotes\":[{\"quote\":\"\",\"person\":\"\",\"era\":\"in Arabic\",\"source\":\"in Arabic or empty\",")
          .append("\"died\":0,\"portrait_query\":\"English name if died before 1960 else empty\",")
          .append("\"era_query\":\"3-5 English words: old painting or manuscript art of the speaker's era, empty if modern\",")
          .append("\"theme_query\":\"2-4 English words: a calm photo matching the mood, never people\"}]}");
        JSONObject j = Gem.json(c, pr.toString(), 0.5, true);
        JSONArray a = j.optJSONArray("quotes");
        List<Cand> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length() && out.size() < n; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Cand q = new Cand();
            q.quote = o.optString("quote", "").trim().replaceAll("^[\"«“]+|[\"»”]+$", "").trim();
            q.person = o.optString("person", "").trim();
            q.era = o.optString("era", "").trim();
            q.source = o.optString("source", "").trim();
            int died = o.optInt("died", 0);
            q.portraitQ = died > 0 && died < 1960 ? o.optString("portrait_query", "").trim() : "";
            q.eraQ = o.optString("era_query", "").trim();
            q.themeQ = o.optString("theme_query", "").trim();
            if (q.themeQ.isEmpty()) q.themeQ = "calm desert sunset";
            if (q.quote.isEmpty() || q.person.isEmpty()) continue;
            out.add(q);
        }
        if (out.isEmpty()) throw new Exception("no answer");
        return out;
    }

    /** The video's data: the quote, who said it, title/description/hashtags. */
    static Poem toPoem(Cand q) {
        Poem p = new Poem();
        p.quote = true;
        p.lang = "ar";
        p.qText = q.quote;
        p.qPerson = q.person;
        p.qInfo = q.era + (q.era.isEmpty() || q.source.isEmpty() ? "" : "  ·  ") + q.source;
        String plain = q.quote.replaceAll("[\\u064B-\\u0652\\u0670]", "");
        String[] w = plain.split("\\s+");
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < w.length && t.length() < 45; i++) t.append(i > 0 ? " " : "").append(w[i]);
        p.title = "«" + t + (t.length() < plain.length() ? "…" : "") + "» — " + q.person;
        p.description = "«" + q.quote + "»\n— " + q.person + (p.qInfo.isEmpty() ? "" : "\n" + p.qInfo);
        p.tags.add("مقولات");
        p.tags.add("حكم");
        p.tags.add(q.person.replace(' ', '_'));
        p.tags.add("اقتباسات");
        p.tags.add("quotes");
        p.checked = true;
        return p;
    }

    static void markUsed(Context c, Poem p) {
        String cur = Prefs.s(c, Prefs.QT_USED, "");
        String line = p.qPerson + ": " + p.qText;
        String next = cur.isEmpty() ? line : cur + "\n" + line;
        String[] lines = next.split("\n");
        if (lines.length > 40) next = String.join("\n", java.util.Arrays.copyOfRange(lines, lines.length - 40, lines.length));
        Prefs.put(c, Prefs.QT_USED, next);
    }
}
