package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tafsir: the explanation is written only from a classical tafsir (Al-Muyassar by default) and simplified for
 * speaking. Nothing is invented; you review and edit it before the video is made.
 */
final class Tafsir {
    static final String[][] SOURCES = {
        {"ar.muyassar", "التفسير الميسّر", "Al-Muyassar (King Fahd Complex) — simple and clear"},
        {"ar.jalalayn", "تفسير الجلالين", "Al-Jalalayn — very concise"},
        {"ar.baghawi", "تفسير البغوي", "Al-Baghawi — classical, more detail"},
        {"ar.waseet", "التفسير الوسيط", "Al-Waseet — detailed"},
        {"ar.qurtubi", "تفسير القرطبي", "Al-Qurtubi — long, rulings"}};

    private Tafsir() {}

    static String sourceName(String id) {
        for (String[] s : SOURCES) if (s[0].equals(id)) return s[1];
        return "التفسير الميسّر";
    }

    static String sourceText(Context c, String edition, int s, int a) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/tafsir/" + edition);
        dir.mkdirs();
        File f = new File(dir, s + "_" + a + ".txt");
        if (f.exists() && f.length() > 0) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        byte[] r = Net.get("https://api.alquran.cloud/v1/ayah/" + s + ":" + a + "/" + edition, new HashMap<>());
        String t = new JSONObject(new String(r, StandardCharsets.UTF_8)).getJSONObject("data").getString("text").trim();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(t.getBytes(StandardCharsets.UTF_8)); }
        return t;
    }

    /** Loads the ayat and the classical tafsir, then writes a short spoken explanation from it with Gemini. */
    static Poem prepare(Context c, int s, int from, int to, String edition, boolean withRecitation) throws Exception {
        Poem p = new Poem();
        p.tafsir = true;
        p.quranSurah = s;
        p.quranFrom = from;
        p.quranTo = to;
        p.tafsirSource = edition;
        p.withRecitation = withRecitation;
        p.poet = Quran.surahTitle(s);
        p.era = "تفسير وبيان";
        StringBuilder src = new StringBuilder(), ay = new StringBuilder();
        for (int a = from; a <= to; a++) {
            String t = Quran.text(c, s, a);
            p.ayat.add(t + " ﴿" + Quran.digits(a) + "﴾");
            ay.append("(").append(a).append(") ").append(t).append('\n');
            String tx = sourceText(c, edition, s, a);
            if (tx.length() > 2500) tx = tx.substring(0, 2500);
            src.append("(").append(a).append(") ").append(tx).append('\n');
        }
        p.sourceText = src.toString().trim();

        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings — it writes the spoken explanation.");
        String prompt =
            "You help a YouTube channel explain the Quran simply and faithfully.\n"
          + "Surah: " + Quran.surahTitle(s) + ", ayat " + from + (to > from ? "–" + to : "") + ".\n"
          + "Ayat:\n" + ay + "\n"
          + "Classical tafsir (" + sourceName(edition) + "):\n" + p.sourceText + "\n\n"
          + "Return ONLY a JSON object with these keys:\n"
          + "\"explanation\": a spoken explanation in clear, warm Modern Standard Arabic, 45 to 110 words, fully diacritized "
          + "(تشكيل كامل) so it is read correctly aloud. Base it ONLY on the tafsir text above: simplify and connect its ideas, "
          + "but add nothing that is not in it — no new rulings, stories, hadiths, numbers or opinions. Do not quote the ayat "
          + "themselves (they are shown on screen). Start naturally, e.g. «في هذه الآية…» or «يُخبرنا الله تعالى…».\n"
          + "\"title\": a YouTube Shorts title in Arabic, at most 60 characters, accurate and respectful, naming the surah.\n"
          + "\"description\": 2 short lines in Arabic summarising the meaning, then a line 'المصدر: " + sourceName(edition) + " (بتصرّف)'.\n"
          + "\"hashtags\": 3 to 5 Arabic hashtags without # and without spaces (use _).";

        JSONObject req = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
            .put("generationConfig", new JSONObject().put("responseMimeType", "application/json").put("temperature", 0.2));
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        java.util.LinkedHashSet<String> models = new java.util.LinkedHashSet<>();
        models.add(Prefs.s(c, Prefs.GEM_TEXT_MODEL));
        models.add("gemini-flash-latest");
        models.add("gemini-flash-lite-latest");
        models.add("gemini-pro-latest");
        String resp = null;
        Exception last = null;
        for (String m : models) {
            try {
                resp = new String(Net.post("https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent", h,
                        req.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;
        JSONArray parts = new JSONObject(resp).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (!part.optBoolean("thought", false)) txt.append(part.optString("text", ""));
        }
        String t = txt.toString();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("Gemini's answer could not be read. Try again.");
        JSONObject j = new JSONObject(t.substring(a, b + 1));
        p.meaning = j.optString("explanation", "").trim();
        p.title = j.optString("title", "").trim();
        p.description = j.optString("description", "").trim();
        JSONArray ht = j.optJSONArray("hashtags");
        if (ht != null) for (int i = 0; i < ht.length() && p.tags.size() < 5; i++) {
            String x = ht.optString(i, "").replace("#", "").trim().replaceAll("\\s+", "_");
            if (!x.isEmpty()) p.tags.add(x);
        }
        p.checked = true;
        return p;
    }

    /** Splits the explanation into short spoken parts (by sentence), each shown on screen while it is said. */
    static List<String> parts(String text) {
        List<String> out = new ArrayList<>();
        String[] sentences = text.trim().split("(?<=[.!؟?؛])\\s+|(?<=،)\\s+(?=\\S+\\s+\\S+\\s+\\S+\\s+\\S+)");
        StringBuilder cur = new StringBuilder();
        for (String sn : sentences) {
            String x = sn.trim();
            if (x.isEmpty()) continue;
            int words = (cur + " " + x).trim().split("\\s+").length;
            if (cur.length() > 0 && words > 22) { out.add(cur.toString().trim()); cur = new StringBuilder(); }
            cur.append(cur.length() > 0 ? " " : "").append(x);
        }
        if (cur.length() > 0) out.add(cur.toString().trim());
        return out;
    }
}
