package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Pick a poem for me": Gemini suggests a famous excerpt matching your choices, then Bayt checks the exact wording
 * against Arabic Wikisource / Wikipedia, so you don't publish misquoted verses.
 */
final class Finder {
    static final String[] THEMES = {"أي موضوع", "الحكمة", "الحب والغزل", "الفخر والشجاعة", "الصبر والأمل", "الحنين والغربة",
            "الصداقة والوفاء", "العتاب", "الرثاء", "المدح", "الوصف والطبيعة", "الزهد والتأمل", "الأخلاق والكرم"};
    static final String[] ERAS = {"أي عصر", "العصر الجاهلي", "صدر الإسلام والعصر الأموي", "العصر العباسي", "الأندلس",
            "عصر النهضة (قبل 1955)"};
    // only poets who died long ago (public domain)
    static final String[] POETS = {"أي شاعر", "امرؤ القيس", "عنترة بن شداد", "زهير بن أبي سلمى", "النابغة الذبياني",
            "طرفة بن العبد", "عمرو بن كلثوم", "الحارث بن حلزة", "الأعشى", "عبيد بن الأبرص", "لبيد بن ربيعة",
            "الشنفرى", "عروة بن الورد", "حاتم الطائي", "الخنساء", "حسان بن ثابت", "كعب بن زهير", "جرير", "الفرزدق", "عمر بن أبي ربيعة",
            "جميل بثينة", "قيس بن الملوح", "كثير عزة", "ذو الرمة", "بشار بن برد", "أبو نواس", "أبو العتاهية", "أبو تمام", "البحتري", "ابن الرومي", "ابن المعتز",
            "المتنبي", "أبو فراس الحمداني", "أبو العلاء المعري", "الشريف الرضي", "ابن زيدون", "ابن هانئ الأندلسي", "ابن خفاجة", "ابن الفارض", "لسان الدين بن الخطيب", "البوصيري",
            "صفي الدين الحلي", "محمود سامي البارودي", "أحمد شوقي", "حافظ إبراهيم", "معروف الرصافي", "خليل مطران",
            "جبران خليل جبران", "أبو القاسم الشابي"};

    private Finder() {}

    static Poem find(Context c, String theme, String era, String poet, int count) throws Exception {
        if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        // poems already used, so we don't repeat
        List<String> avoid = new ArrayList<>();
        JSONArray h = Generator.history(c);
        for (int i = Math.max(0, h.length() - 120); i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            JSONObject pj = e == null ? null : e.optJSONObject("poem");
            if (pj == null || pj.optBoolean("tf") || pj.optBoolean("sty") || pj.optInt("qs", 0) > 0) continue;
            JSONArray vs = pj.optJSONArray("verses");
            if (vs != null && vs.length() > 0) avoid.add(Poem.key(vs.optJSONArray(0).optString(0)));
        }

        Poem best = null;
        int bestScore = -1;
        for (int attempt = 0; attempt < 3; attempt++) {
            String prompt = "Choose ONE authentic excerpt of exactly " + count + " consecutive verse(s) (بيت) of Arabic poetry.\n"
                + "Theme: " + theme + ". Era: " + era + ". Poet: " + poet + ".\n"
                + "Rules: the poet must have died before 1955. The verses must be REAL and quoted exactly as in the poet's diwan — "
                + "prefer famous, often-quoted lines you are sure of; never compose or alter verses. Each verse has two hemistichs. "
                + "Advertiser-friendly only (no obscenity or vulgar insults). "
                + (attempt > 0 ? "Choose a different, even better-known excerpt than before. " : "")
                + (avoid.isEmpty() ? "" : "Do not choose excerpts that start with any of these (letters only): " + new JSONArray(avoid) + ". ")
                + "\nReturn ONLY JSON: {\"poet\": \"…\", \"verses\": [[\"first hemistich\", \"second hemistich\"], …]}";
            JSONObject j = Story.gemini(c, prompt, 0.9);
            JSONArray vs = j.optJSONArray("verses");
            if (vs == null || vs.length() == 0) continue;
            Poem p = new Poem();
            p.poet = j.optString("poet", poet.equals("أي شاعر") ? "" : poet).trim();
            for (int i = 0; i < vs.length() && i < count; i++) {
                JSONArray v = vs.optJSONArray(i);
                if (v != null && !v.optString(0).trim().isEmpty()) p.verses.add(new Poem.Verse(v.optString(0), v.optString(1, "")));
            }
            if (p.verses.isEmpty()) continue;
            if (avoid.contains(Poem.key(p.verses.get(0).a))) continue;
            int found = 0, total = 0;
            for (Poem.Verse v : p.verses) {
                for (String hm : new String[]{v.a, v.b}) {
                    if (hm.trim().isEmpty()) continue;
                    total++;
                    if (exists(hm)) found++;
                }
            }
            int score = total == 0 ? 0 : found * 100 / total;
            if (score >= 50) { p.verified = 1; return p; }
            if (score > bestScore) { bestScore = score; best = p; }
        }
        if (best == null) throw new Exception("Couldn't find a poem for these choices. Try a different theme or poet.");
        best.verified = 0;
        return best;
    }

    /** True if this hemistich appears word for word on Arabic Wikisource or Wikipedia. */
    static boolean exists(String hemistich) {
        String plain = hemistich.replaceAll("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]", "")
                .replaceAll("[^\\p{L}\\s]", " ").trim().replaceAll("\\s+", " ");
        if (plain.split(" ").length < 2) return false;
        Map<String, String> ua = new HashMap<>();
        ua.put("User-Agent", Story.UA);
        for (String site : new String[]{"ar.wikisource.org", "ar.wikipedia.org"}) {
            try {
                String url = "https://" + site + "/w/api.php?action=query&list=search&format=json&srlimit=1&srinfo=totalhits&srprop=&srsearch="
                        + URLEncoder.encode("\"" + plain + "\"", "UTF-8");
                JSONObject j = new JSONObject(new String(Net.get(url, ua), StandardCharsets.UTF_8));
                if (j.getJSONObject("query").getJSONObject("searchinfo").optInt("totalhits", 0) > 0) return true;
            } catch (Exception ignored) { }
        }
        return false;
    }
}
