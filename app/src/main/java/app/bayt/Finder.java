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

        // ONE request for 3 candidate excerpts, then check them all at the same time (much faster than one by one)
        String prompt = "Give 3 different authentic excerpts, each of exactly " + count + " consecutive verse(s) (بيت) of Arabic poetry.\n"
            + "Theme: " + theme + ". Era: " + era + ". Poet: " + poet + ".\n"
            + "Rules: poets who died before 1955 only. The verses must be REAL and quoted exactly as in the poet's diwan; "
            + "prefer famous, often-quoted lines you are sure of; never compose or alter verses. "
            + "Advertiser-friendly only (no obscenity or vulgar insults). Put the one you are most sure of first. "
            + (avoid.isEmpty() ? "" : "Do not choose excerpts that start with any of these (letters only): " + avoid + ". ")
            + "\nWrite them in EXACTLY this plain-text format, nothing else:\n"
            + "POET: <poet name>\n<first hemistich> || <second hemistich>\n(one line per verse)\n===\n"
            + "POET: <poet name>\n…\n===\nPOET: …";
        String answer = Gem.text(c, prompt, 0.8, true);   // quick model; plain text so quotes in verses can't break anything
        List<Poem> cands = new ArrayList<>();
        for (String block : answer.split("\\n\\s*={3,}\\s*\\n|^\\s*={3,}\\s*$")) {
            Poem p = new Poem();
            for (String line : block.split("\\n")) {
                String ln = line.trim().replace("**", "").replaceAll("^[\\-*•\\d.)\\s]+(?=\\p{InArabic})", "");
                if (ln.isEmpty() || ln.startsWith("```")) continue;
                if (ln.toUpperCase().startsWith("POET:") || ln.startsWith("الشاعر:")) {
                    p.poet = ln.substring(ln.indexOf(':') + 1).trim();
                    continue;
                }
                if (!Poem.hasArabic(ln)) continue;
                String[] hs = ln.split("\\s*\\|\\|\\s*|\\s*\\*{3}\\s*|\\s*…\\s*");
                String h1 = hs[0].replace("\"", "").trim(), h2 = hs.length > 1 ? hs[1].replace("\"", "").trim() : "";
                if (!h1.isEmpty() && p.verses.size() < count) p.verses.add(new Poem.Verse(h1, h2));
            }
            if (p.verses.isEmpty() || avoid.contains(Poem.key(p.verses.get(0).a))) continue;
            if (p.poet.isEmpty() && !poet.equals("أي شاعر")) p.poet = poet;
            cands.add(p);
            if (cands.size() >= 3) break;
        }
        if (cands.isEmpty()) throw new Exception("Couldn't find a poem for these choices. Try a different theme or poet.");

        // check up to 2 hemistichs per candidate (first and last), all in parallel
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        List<List<java.util.concurrent.Future<Boolean>>> checks = new ArrayList<>();
        try {
            for (Poem p : cands) {
                List<java.util.concurrent.Future<Boolean>> fs = new ArrayList<>();
                Poem.Verse first = p.verses.get(0), last = p.verses.get(p.verses.size() - 1);
                for (String hm : new String[]{first.a, last.b.isEmpty() ? last.a : last.b}) {
                    final String h2 = hm;
                    fs.add(pool.submit(() -> exists(h2)));
                }
                checks.add(fs);
            }
            Poem best = cands.get(0);
            int bestScore = -1;
            for (int i = 0; i < cands.size(); i++) {
                int found = 0, total = 0;
                for (java.util.concurrent.Future<Boolean> f : checks.get(i)) {
                    total++;
                    try { if (f.get(20, java.util.concurrent.TimeUnit.SECONDS)) found++; } catch (Exception ignored) { }
                }
                int score = total == 0 ? 0 : found * 100 / total;
                if (score >= 50) { cands.get(i).verified = 1; return cands.get(i); }   // first verified, in Gemini's order
                if (score > bestScore) { bestScore = score; best = cands.get(i); }
            }
            best.verified = 0;
            return best;
        } finally {
            pool.shutdownNow();
        }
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
                JSONObject j = new JSONObject(new String(Net.quickGet(url, ua), StandardCharsets.UTF_8));
                if (j.getJSONObject("query").getJSONObject("searchinfo").optInt("totalhits", 0) > 0) return true;
            } catch (Exception ignored) { }
        }
        return false;
    }
}
