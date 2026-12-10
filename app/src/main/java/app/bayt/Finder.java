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

/**
 * "Pick a poem for me" from Qafiyah (qafiyah.com) — an open Arabic poetry reference with 340,000+ real poems,
 * searchable by poet, era and theme. The verses are always the real text, with its diacritics. No AI is used to find
 * them, so nothing can be invented and no Gemini tokens are spent. Free API, no key (60 requests an hour).
 */
final class Finder {
    static final String API = "https://api.qafiyah.com/v1";

    // shown before the live lists are loaded
    // the library's own themes (Qafiyah calls love poetry "النسيب"), with their slugs so they work even before the list loads
    static final String[] THEMES = {"أي موضوع", "الغزل (النسيب)", "الحكمة", "المديح", "الفخر والحماسة", "الرثاء", "الزهد",
            "العتاب", "الوصف", "الهجاء", "المتفرقات"};
    static final String[] THEME_SLUGS = {"", "alnasib", "alhikma", "almadih", "alhamasa", "alritha", "alzuhd",
            "alitab", "alwasf", "alhija", "almutafarriqat"};
    static final String[] ERAS = {"أي عصر", "العصر الجاهلي", "صدر الإسلام", "العصر الأموي", "العصر العباسي", "الأندلس"};
    // only poets who died long ago (public domain)
    static final String[] POETS = {"أي شاعر", "امرؤ القيس", "عنترة بن شداد", "زهير بن أبي سلمى", "النابغة الذبياني",
            "طرفة بن العبد", "عمرو بن كلثوم", "الحارث بن حلزة", "الأعشى", "عبيد بن الأبرص", "لبيد بن ربيعة", "الشنفرى",
            "عروة بن الورد", "حاتم الطائي", "الخنساء", "حسان بن ثابت", "كعب بن زهير", "جرير", "الفرزدق", "عمر بن أبي ربيعة",
            "جميل بثينة", "قيس بن الملوح", "كثير عزة", "ذو الرمة", "بشار بن برد", "أبو نواس", "أبو العتاهية", "أبو تمام",
            "البحتري", "ابن الرومي", "ابن المعتز", "المتنبي", "أبو فراس الحمداني", "أبو العلاء المعري", "الشريف الرضي",
            "ابن زيدون", "ابن هانئ الأندلسي", "ابن خفاجة", "ابن الفارض", "لسان الدين بن الخطيب", "البوصيري",
            "صفي الدين الحلي", "محمود سامي البارودي", "أحمد شوقي", "حافظ إبراهيم", "معروف الرصافي", "خليل مطران",
            "جبران خليل جبران", "أبو القاسم الشابي"};
    // eras that are always public domain, used when no era/poet is chosen
    static final String[] CLASSICAL = {"jahili", "islami", "umawi", "abbasi"};

    private Finder() {}

    private static Map<String, String> ua() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", Story.UA);
        h.put("Accept", "application/json");
        return h;
    }

    private static JSONObject get(String path) throws Exception {
        try {
            return new JSONObject(new String(Net.quickGet(API + path, ua()), StandardCharsets.UTF_8));
        } catch (Net.HttpError e) {
            if (e.code == 429) throw new Exception("The poetry library's free limit (60 searches an hour) is used up. Try again in a little while, or paste a poem.");
            throw e;
        }
    }

    // ---------------- live lists of themes and eras (cached for a month)

    /** {names, slugs} of the library's themes or eras, from cache; null if not loaded yet. */
    static String[][] cached(Context c, String what) {
        try {
            File f = new File(c.getFilesDir(), "qafiyah-" + what + ".json");
            if (!f.exists()) return null;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            String[] names = new String[a.length() + 1], slugs = new String[a.length() + 1];
            names[0] = what.equals("themes") ? THEMES[0] : ERAS[0];
            slugs[0] = "";
            for (int i = 0; i < a.length(); i++) {
                names[i + 1] = a.getJSONObject(i).optString("name");
                slugs[i + 1] = a.getJSONObject(i).optString("slug");
            }
            return new String[][]{names, slugs};
        } catch (Exception e) {
            return null;
        }
    }

    /** Downloads the lists of themes and eras once (2 requests), so the menus match the library exactly. */
    static void refreshLists(Context c) {
        for (String what : new String[]{"themes", "eras"}) {
            File f = new File(c.getFilesDir(), "qafiyah-" + what + ".json");
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400000L) continue;
            try {
                JSONObject j = get("/" + what);
                JSONArray d = j.optJSONArray("data");
                if (d == null || d.length() == 0) continue;
                JSONArray out = new JSONArray();
                for (int i = 0; i < d.length(); i++) {
                    JSONObject o = d.getJSONObject(i);
                    String slug = o.optString("slug");
                    if (what.equals("eras") && slug.equals("unknown")) continue;
                    out.put(new JSONObject().put("name", o.optString("name")).put("slug", slug));
                }
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(out.toString().getBytes(StandardCharsets.UTF_8)); }
            } catch (Exception ignored) { }
        }
    }

    /** Library slug for a menu choice (exact name from the live list, or the closest word match). */
    private static String slugFor(Context c, String what, String name) {
        if (name.equals(THEMES[0]) || name.equals(ERAS[0])) return "";
        if (what.equals("themes")) {
            for (int i = 1; i < THEMES.length; i++) if (THEMES[i].equals(name)) return THEME_SLUGS[i];
            if (name.contains("غزل") || name.contains("نسيب")) return "alnasib";
            if (name.contains("فخر") || name.contains("حماس")) return "alhamasa";
            if (name.contains("مدح") || name.contains("مديح")) return "almadih";
        }
        String[][] list = cached(c, what);
        if (list == null) { refreshLists(c); list = cached(c, what); }
        if (list == null) return "";
        String want = Poem.key(name.replace("العصر", "").replace("ال", ""));
        for (int i = 1; i < list[0].length; i++) if (list[0][i].equals(name)) return list[1][i];
        for (int i = 1; i < list[0].length; i++) {
            String have = Poem.key(list[0][i].replace("العصر", "").replace("ال", ""));
            if (!have.isEmpty() && (have.contains(want) || want.contains(have))) return list[1][i];
        }
        return "";
    }

    /** Library slug of a poet (looked up by name once, then cached). */
    private static String poetSlug(Context c, String name) throws Exception {
        String key = "qpoet_" + Util.sha1(name).substring(0, 10);
        String s = Prefs.s(c, key, "");
        if (!s.isEmpty()) return s;
        JSONObject j = get("/poets?q=" + URLEncoder.encode(name, "UTF-8"));
        JSONArray d = j.optJSONArray("data");
        if (d == null || d.length() == 0) return "";
        // best: exact name, else the one with the most poems
        String best = "";
        long most = -1;
        for (int i = 0; i < d.length(); i++) {
            JSONObject p = d.getJSONObject(i);
            if (Poem.key(p.optString("name")).equals(Poem.key(name))) { best = p.optString("slug"); break; }
            if (p.optLong("poemsCount") > most) { most = p.optLong("poemsCount"); best = p.optString("slug"); }
        }
        if (!best.isEmpty()) Prefs.put(c, key, best);
        return best;
    }

    // ---------------- find

    static Poem find(Context c, String theme, String era, String poet, int count) throws Exception {
        Random r = new Random();
        List<String> used = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.P_USED, "").split("\n")));

        Gem.step = "Searching the poetry library";
        StringBuilder q = new StringBuilder("/poems?");
        if (!poet.equals(POETS[0])) {
            String ps = poetSlug(c, poet);
            if (ps.isEmpty()) throw new Exception("“" + poet + "” wasn't found in the poetry library. Choose another poet.");
            q.append("poet=").append(ps).append('&');
        } else {
            String es = slugFor(c, "eras", era);
            if (es.isEmpty()) es = CLASSICAL[r.nextInt(CLASSICAL.length)];   // classical = always public domain
            q.append("era=").append(es).append('&');
        }
        String ts = slugFor(c, "themes", theme);
        if (!ts.isEmpty()) q.append("theme=").append(ts).append('&');

        JSONObject page = get(q.toString());
        // go one or two pages further at random, so it isn't always the same poems
        for (int hop = r.nextInt(3); hop > 0 && !page.isNull("next") && !page.optString("next", "").isEmpty(); hop--) {
            try { page = get(q + "cursor=" + URLEncoder.encode(page.getString("next"), "UTF-8")); } catch (Exception e) { break; }
        }
        JSONArray items = page.optJSONArray("data");
        if (items == null || items.length() == 0)
            throw new Exception("No poems found for this choice. Try “أي موضوع” or another poet.");
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.getJSONObject(i);
            if (!used.contains(it.optString("slug"))) list.add(it);
        }
        if (list.isEmpty()) for (int i = 0; i < items.length(); i++) list.add(items.getJSONObject(i));
        Collections.shuffle(list, r);

        for (int tries = 0; tries < Math.min(3, list.size()); tries++) {
            String slug = list.get(tries).optString("slug");
            Gem.step = "Opening the poem";
            JSONObject d = get("/poems/" + URLEncoder.encode(slug, "UTF-8")).getJSONObject("data");
            JSONArray vs = d.optJSONArray("verses");
            if (vs == null) continue;
            List<Poem.Verse> verses = new ArrayList<>();
            for (int i = 0; i < vs.length(); i++) {
                JSONArray v = vs.optJSONArray(i);
                if (v == null) continue;
                verses.add(new Poem.Verse(v.optString(0, ""), v.length() > 1 ? v.optString(1, "") : ""));
            }
            // a passage of `count` consecutive full verses (both halves), from the start or from a random place
            List<Integer> starts = new ArrayList<>();
            for (int s = 0; s + count <= verses.size(); s++) {
                boolean ok = true;
                for (int k = s; k < s + count; k++) if (verses.get(k).a.isEmpty() || verses.get(k).b.isEmpty()) { ok = false; break; }
                if (ok) starts.add(s);
            }
            if (starts.isEmpty()) continue;
            int start = starts.contains(0) && r.nextInt(3) == 0 ? 0 : starts.get(r.nextInt(starts.size()));
            Poem p = new Poem();
            JSONObject pr = d.optJSONObject("poet");
            p.poet = pr != null ? pr.optString("name", poet) : poet;
            if (p.poet.isEmpty() || p.poet.equals(POETS[0])) p.poet = "";
            for (int k = start; k < start + count; k++) p.verses.add(verses.get(k));
            p.verified = 1;
            p.sourceTitle = d.optString("title", "");
            p.sourceUrl = "https://qafiyah.com/poems/" + slug;
            used.add(slug);
            while (used.size() > 3000) used.remove(0);
            Prefs.put(c, Prefs.P_USED, android.text.TextUtils.join("\n", used));
            Gem.step = "";
            return p;
        }
        Gem.step = "";
        throw new Exception("These poems were too short for " + count + " verses. Try again or choose fewer verses.");
    }
}
