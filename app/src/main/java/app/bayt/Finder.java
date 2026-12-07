package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Pick a poem for me" from a REAL library: Arabic Wikisource (ويكي مصدر), which holds the poets' diwans.
 * The verses are always copied from the poem's page — nothing is written by AI. Gemini (quick model) only chooses
 * which passage of the real poems fits the theme.
 */
final class Finder {
    static final String[] THEMES = {"أي موضوع", "الحكمة", "الحب والغزل", "الفخر والشجاعة", "الصبر والأمل", "الحنين والغربة",
            "الصداقة والوفاء", "العتاب", "الرثاء", "المدح", "الوصف والطبيعة", "الزهد والتأمل", "الأخلاق والكرم"};
    static final String[] ERAS = {"أي عصر", "العصر الجاهلي", "صدر الإسلام والعصر الأموي", "العصر العباسي", "الأندلس",
            "عصر النهضة (قبل 1955)"};

    // {poet, era index in ERAS (0 = later/other)} — only poets who died long ago (public domain)
    static final String[][] POET_ERA = {
        {"امرؤ القيس", "1"}, {"عنترة بن شداد", "1"}, {"زهير بن أبي سلمى", "1"}, {"النابغة الذبياني", "1"}, {"طرفة بن العبد", "1"},
        {"عمرو بن كلثوم", "1"}, {"الحارث بن حلزة", "1"}, {"الأعشى", "1"}, {"عبيد بن الأبرص", "1"}, {"لبيد بن ربيعة", "1"},
        {"الشنفرى", "1"}, {"عروة بن الورد", "1"}, {"حاتم الطائي", "1"}, {"الخنساء", "1"},
        {"حسان بن ثابت", "2"}, {"كعب بن زهير", "2"}, {"جرير", "2"}, {"الفرزدق", "2"}, {"عمر بن أبي ربيعة", "2"},
        {"جميل بثينة", "2"}, {"قيس بن الملوح", "2"}, {"كثير عزة", "2"}, {"ذو الرمة", "2"},
        {"بشار بن برد", "3"}, {"أبو نواس", "3"}, {"أبو العتاهية", "3"}, {"أبو تمام", "3"}, {"البحتري", "3"}, {"ابن الرومي", "3"},
        {"ابن المعتز", "3"}, {"المتنبي", "3"}, {"أبو فراس الحمداني", "3"}, {"أبو العلاء المعري", "3"}, {"الشريف الرضي", "3"},
        {"ابن زيدون", "4"}, {"ابن هانئ الأندلسي", "4"}, {"ابن خفاجة", "4"}, {"لسان الدين بن الخطيب", "4"},
        {"ابن الفارض", "0"}, {"البوصيري", "0"}, {"صفي الدين الحلي", "0"},
        {"محمود سامي البارودي", "5"}, {"أحمد شوقي", "5"}, {"حافظ إبراهيم", "5"}, {"معروف الرصافي", "5"}, {"خليل مطران", "5"},
        {"جبران خليل جبران", "5"}, {"أبو القاسم الشابي", "5"}};

    static final String[] POETS;
    static {
        POETS = new String[POET_ERA.length + 1];
        POETS[0] = "أي شاعر";
        for (int i = 0; i < POET_ERA.length; i++) POETS[i + 1] = POET_ERA[i][0];
    }

    static final String API = "https://ar.wikisource.org/w/api.php?format=json&formatversion=2&";

    private Finder() {}

    private static Map<String, String> ua() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", Story.UA);
        return h;
    }

    private static JSONObject api(String q) throws Exception {
        return new JSONObject(new String(Net.get(API + q, ua()), StandardCharsets.UTF_8));
    }

    static Poem find(Context c, String theme, String era, String poet, int count) throws Exception {
        Random r = new Random();
        // which poets to look in
        List<String> poets = new ArrayList<>();
        if (!poet.equals(POETS[0])) poets.add(poet);
        else {
            int eraIdx = Arrays.asList(ERAS).indexOf(era);
            for (String[] pe : POET_ERA) if (eraIdx <= 0 || Integer.parseInt(pe[1]) == eraIdx) poets.add(pe[0]);
            Collections.shuffle(poets, r);
        }
        List<String> used = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.P_USED, "").split("\n")));

        StringBuilder diag = new StringBuilder();
        for (int attempt = 0; attempt < Math.min(6, poets.size()); attempt++) {
            String name = poets.get(attempt);
            Gem.step = "Opening the diwan of " + name + " on Wikisource";
            List<String> titles;
            try { titles = poemsOf(c, name); } catch (Exception e) { diag.append(name).append(": ").append(e.getMessage()).append("; "); continue; }
            if (titles.isEmpty()) { diag.append(name).append(": no diwan found; "); continue; }
            Collections.shuffle(titles, r);
            // read 4 real poems at once
            List<String> pick = new ArrayList<>();
            for (String t : titles) { if (!used.contains(t)) pick.add(t); if (pick.size() >= 4) break; }
            if (pick.isEmpty()) continue;
            Gem.step = "Reading " + pick.size() + " poems by " + name;
            List<String[]> poems = new ArrayList<>();      // {title}
            List<List<Poem.Verse>> verses = new ArrayList<>();
            // read the poems as the page shows them (rendered), in parallel — works whatever templates the page uses
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
            List<java.util.concurrent.Future<List<Poem.Verse>>> fs = new ArrayList<>();
            for (String t : pick) fs.add(pool.submit(() -> readPoem(t)));
            for (int i = 0; i < fs.size(); i++) {
                try {
                    List<Poem.Verse> vs = fs.get(i).get(25, java.util.concurrent.TimeUnit.SECONDS);
                    int full = 0;
                    for (Poem.Verse v : vs) if (!v.b.isEmpty()) full++;
                    if (full >= count) { poems.add(new String[]{pick.get(i)}); verses.add(vs); }
                    else diag.append(pick.get(i)).append(": ").append(vs.size()).append(" verses; ");
                } catch (Exception e) {
                    diag.append(pick.get(i)).append(": ").append(e.getMessage()).append("; ");
                }
            }
            pool.shutdownNow();
            if (poems.isEmpty()) continue;

            int pi = 0, start = 0;
            boolean anyTheme = theme.equals(THEMES[0]);
            if (!anyTheme) {
                // Gemini only CHOOSES a passage from the real text; it never writes verses
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < poems.size(); k++) {
                    sb.append("POEM ").append(k + 1).append('\n');
                    List<Poem.Verse> vs = verses.get(k);
                    for (int v = 0; v < vs.size() && v < 35; v++)
                        sb.append(v + 1).append(") ").append(vs.get(v).a).append(" … ").append(vs.get(v).b).append('\n');
                }
                String prompt = "These are real classical Arabic poems. Choose the best passage of exactly " + count
                    + " consecutive verse(s) whose meaning is about: " + theme + ". It must make sense on its own and be advertiser-friendly. "
                    + "Answer ONLY with two numbers: the poem number and the first verse number, like: 2 7\n\n" + sb;
                Gem.step = "Choosing the best passage";
                try {
                    String ans = Gem.text(c, prompt, 0.2, true);
                    Matcher m = Pattern.compile("(\\d+)\\D+(\\d+)").matcher(ans);
                    if (m.find()) { pi = Integer.parseInt(m.group(1)) - 1; start = Integer.parseInt(m.group(2)) - 1; }
                } catch (Exception ignored) { }
            } else {
                pi = r.nextInt(poems.size());
                start = r.nextBoolean() ? 0 : r.nextInt(Math.max(1, verses.get(pi).size() - count + 1));
            }
            if (pi < 0 || pi >= poems.size()) pi = 0;
            List<Poem.Verse> vs = verses.get(pi);
            start = Math.max(0, Math.min(start, vs.size() - count));
            Poem p = new Poem();
            p.poet = name;
            for (int k = start; k < vs.size() && p.verses.size() < count; k++) p.verses.add(vs.get(k));
            p.verified = 1;                       // copied from the poet's diwan on Wikisource
            p.sourceTitle = poems.get(pi)[0];
            used.add(p.sourceTitle);
            while (used.size() > 2000) used.remove(0);
            Prefs.put(c, Prefs.P_USED, android.text.TextUtils.join("\n", used));
            Gem.step = "";
            return p;
        }
        Gem.step = "";
        String d = diag.toString();
        if (d.length() > 400) d = d.substring(0, 400);
        throw new Exception("Couldn't get verses from Wikisource right now. Try another poet or check the internet.\n\nDetails: " + d);
    }

    /** Titles of the poet's poems on Wikisource (category of the poet; cached for 30 days). */
    static List<String> poemsOf(Context c, String name) throws Exception {
        File dir = new File(c.getFilesDir(), "diwan");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(name) + ".json");
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400000L) {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            List<String> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
            if (!out.isEmpty()) return out;
        }
        List<String> out = members("تصنيف:" + name);
        if (out.size() < 3) {   // the category may have a slightly different name: search for it
            JSONObject s = api("action=query&list=search&srnamespace=14&srlimit=5&srsearch=" + URLEncoder.encode(name, "UTF-8"));
            JSONArray hits = s.getJSONObject("query").optJSONArray("search");
            if (hits != null) for (int i = 0; i < hits.length() && out.size() < 3; i++) {
                String t = hits.getJSONObject(i).optString("title");
                if (t.contains(name.split(" ")[0])) out = members(t);
            }
        }
        if (!out.isEmpty())
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(new JSONArray(out).toString().getBytes(StandardCharsets.UTF_8)); }
        return out;
    }

    private static List<String> members(String category) throws Exception {
        List<String> out = new ArrayList<>();
        String cont = "";
        for (int page = 0; page < 4; page++) {
            JSONObject j = api("action=query&list=categorymembers&cmtype=page&cmnamespace=0&cmlimit=500&cmtitle="
                    + URLEncoder.encode(category, "UTF-8") + (cont.isEmpty() ? "" : "&cmcontinue=" + URLEncoder.encode(cont, "UTF-8")));
            JSONArray m = j.getJSONObject("query").optJSONArray("categorymembers");
            if (m != null) for (int i = 0; i < m.length(); i++) out.add(m.getJSONObject(i).getString("title"));
            JSONObject cn = j.optJSONObject("continue");
            if (cn == null) break;
            cont = cn.optString("cmcontinue", "");
            if (cont.isEmpty()) break;
        }
        return out;
    }

    /** Reads one poem page as rendered HTML and turns it into verses. */
    static List<Poem.Verse> readPoem(String title) throws Exception {
        JSONObject j = api("action=parse&prop=text&disableeditsection=1&disabletoc=1&redirects=1&page=" + URLEncoder.encode(title, "UTF-8"));
        JSONObject p = j.optJSONObject("parse");
        if (p == null) throw new Exception("page not found");
        String html = p.optString("text", "");
        html = html.replaceAll("(?s)<style.*?</style>", "").replaceAll("(?s)<script.*?</script>", "")
                   .replaceAll("(?s)<sup.*?</sup>", "");
        // every block, line or table-cell break becomes a new line
        html = html.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</td>|</tr>|</li>|</dd>|</h\\d>|</th>", "<br>");
        String text = android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_LEGACY).toString();
        return parseLines(text);
    }

    /** Lines of a poem page → verses; pairs hemistichs so the second halves share the rhyme. */
    static List<Poem.Verse> parseLines(String text) {
        List<String> lines = new ArrayList<>();
        boolean hasSeparators = false;
        for (String line : text.split("\n")) {
            String t = line.replace(' ', ' ').trim().replaceAll("\\s+", " ");
            if (t.isEmpty() || !Poem.hasArabic(t)) continue;
            if (t.length() < 8 || t.length() > 160) continue;
            if (t.matches(".*(المؤلف|ويكي|تصنيف|انتقل إلى|الصفحة|السابق|التالي|←|→|هذا العمل|الملكية العامة|مشاع).*")) continue;
            if (t.contains("***") || t.contains("…")) hasSeparators = true;
            lines.add(t);
        }
        if (hasSeparators) {
            List<Poem.Verse> out = new ArrayList<>();
            for (Poem.Verse v : Poem.parse(android.text.TextUtils.join("\n", lines))) if (!v.b.isEmpty()) out.add(v);
            if (out.size() >= 2) return out;
        }
        // one hemistich per line: try both alignments and keep the one whose second halves rhyme best
        List<Poem.Verse> best = new ArrayList<>();
        int bestScore = -1;
        for (int off = 0; off <= 1; off++) {
            List<Poem.Verse> vs = new ArrayList<>();
            Map<Character, Integer> rhyme = new HashMap<>();
            for (int i = off; i + 1 < lines.size(); i += 2) {
                Poem.Verse v = new Poem.Verse(lines.get(i), lines.get(i + 1));
                vs.add(v);
                String k = Poem.key(v.b);
                if (!k.isEmpty()) rhyme.merge(k.charAt(k.length() - 1), 1, Integer::sum);
            }
            int score = 0;
            for (int n : rhyme.values()) score = Math.max(score, n);
            if (score > bestScore) { bestScore = score; best = vs; }
        }
        // drop leading/trailing pairs that break the rhyme (title or author lines)
        if (best.size() > 3) {
            Map<Character, Integer> rhyme = new HashMap<>();
            for (Poem.Verse v : best) { String k = Poem.key(v.b); if (!k.isEmpty()) rhyme.merge(k.charAt(k.length() - 1), 1, Integer::sum); }
            char main = 0;
            int mx = 0;
            for (Map.Entry<Character, Integer> e : rhyme.entrySet()) if (e.getValue() > mx) { mx = e.getValue(); main = e.getKey(); }
            while (!best.isEmpty()) { String k = Poem.key(best.get(0).b); if (!k.isEmpty() && k.charAt(k.length() - 1) == main) break; best.remove(0); }
            while (!best.isEmpty()) { String k = Poem.key(best.get(best.size() - 1).b); if (!k.isEmpty() && k.charAt(k.length() - 1) == main) break; best.remove(best.size() - 1); }
        }
        return best;
    }

    private static final Pattern BAYT = Pattern.compile("\\{\\{\\s*(?:ب|بيت|شطر|أبيات|شطران|بيتان)\\s*\\|([^|{}]*)\\|([^|{}]*)[^{}]*\\}\\}");

    /** Wikisource page text → verses. */
    static List<Poem.Verse> parse(String wt) {
        String s = wt;
        s = s.replaceAll("(?s)<ref[^>]*>.*?</ref>", "").replaceAll("<ref[^>]*/>", "");
        Matcher m = BAYT.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement("\n" + m.group(1).trim() + " *** " + m.group(2).trim() + "\n"));
        m.appendTail(sb);
        s = sb.toString();
        s = s.replaceAll("(?s)\\{\\{[^{}]*\\}\\}", "\n");          // other templates (header, notes)
        s = s.replaceAll("(?s)\\{\\{[^{}]*\\}\\}", "\n");
        s = s.replaceAll("\\[\\[(?:تصنيف|Category|ملف|File|صورة)[^\\]]*\\]\\]", "");
        s = s.replaceAll("\\[\\[[^\\]|]*\\|([^\\]]*)\\]\\]", "$1").replaceAll("\\[\\[([^\\]]*)\\]\\]", "$1");
        s = s.replaceAll("<br\\s*/?>", "\n").replaceAll("<[^>]+>", " ").replace("'''", "").replace("''", "")
             .replace("&nbsp;", " ").replace("__NOTOC__", "");
        StringBuilder keep = new StringBuilder();
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("=") || t.startsWith("|") || t.startsWith("!") || t.startsWith("{|") || t.startsWith("*") || t.startsWith(":")) continue;
            t = t.replaceAll("^\\d+[.\\-)]\\s*", "");
            keep.append(t).append('\n');
        }
        List<Poem.Verse> raw = Poem.parse(keep.toString());
        List<Poem.Verse> out = new ArrayList<>();
        for (Poem.Verse v : raw) if (v.a.split("\\s+").length >= 2 && v.a.length() < 90 && v.b.length() < 90) out.add(v);
        return out;
    }
}
