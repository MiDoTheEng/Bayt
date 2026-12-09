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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Strange-but-true stories. Topics come from Wikipedia's "Unusual articles" list; the script is written only from the
 * article's own text (no invented facts), in English or Arabic, and you review it before the video is made.
 */
final class Story {
    static final String UA = "Bayt/1.6 (https://github.com/MiDoTheEng/bayt; Android video app)";
    static final String EN = "en.wikipedia.org", AR = "ar.wikipedia.org";

    private Story() {}

    private static Map<String, String> ua() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", UA);
        return h;
    }

    private static JSONObject api(String q) throws Exception { return api(EN, q); }

    private static JSONObject api(String host, String q) throws Exception {
        return new JSONObject(new String(Net.get("https://" + host + "/w/api.php?format=json&formatversion=2&" + q, ua()),
                StandardCharsets.UTF_8));
    }

    static String host(Poem p) { return p.sourceUrl.contains(AR) ? AR : EN; }

    /**
     * Arabic stories are ARAB stories: strange-but-true events of Arab and Islamic history and the Arab world, found on
     * Arabic Wikipedia and told from the Arabic article — never a foreign story translated.
     */
    static final String[] AR_SEARCHES = {
        "حادثة غريبة", "واقعة غريبة", "حادثة عجيبة", "لغز تاريخي", "لغز لم يحل", "اختفاء غامض", "ظاهرة غريبة",
        "أغرب حادثة", "طرائف التاريخ", "نوادر تاريخية", "حادثة تاريخية مصر", "حادثة القاهرة", "حادثة الإسكندرية",
        "حادثة بغداد", "حادثة دمشق", "حادثة حلب", "حادثة القدس", "حادثة مكة", "حادثة المدينة المنورة", "حادثة بيروت",
        "حادثة تونس", "حادثة الجزائر", "حادثة المغرب", "حادثة اليمن", "حادثة الكويت", "حادثة الإمارات", "حادثة عمان",
        "حادثة السعودية", "حادثة ليبيا", "حادثة السودان", "حادثة الأردن", "حادثة الأندلس", "الدولة العباسية حادثة",
        "الدولة الفاطمية حادثة", "المماليك حادثة", "الدولة الأموية حادثة", "سيل تاريخي", "زلزال تاريخي عربي",
        "كنز أثري اكتشاف", "اكتشاف أثري مصر", "مقبرة اكتشاف صدفة", "سرقة شهيرة", "خدعة شهيرة", "سفينة غرقت عربية",
        "طائرة اختفت", "قصة حقيقية عجيبة", "معجزة نجاة", "نجا بأعجوبة", "حيلة تاريخية", "محاكمة غريبة"};

    /** Up to ~150 Arabic Wikipedia article titles from a few random searches (cached per search for 30 days). */
    static List<String> arabTitles(Context c, Random r) throws Exception {
        List<String> qs = new ArrayList<>(Arrays.asList(AR_SEARCHES));
        Collections.shuffle(qs, r);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        File dir = new File(c.getFilesDir(), "story-ar");
        dir.mkdirs();
        Exception last = null;
        for (String q : qs.subList(0, 4)) {
            File f = new File(dir, Util.sha1(q) + ".json");
            try {
                JSONArray a;
                if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400000L) {
                    a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                } else {
                    JSONObject j = api(AR, "action=query&list=search&srnamespace=0&srlimit=50&srwhat=text&srsearch="
                            + URLEncoder.encode(q, "UTF-8"));
                    JSONArray res = j.getJSONObject("query").getJSONArray("search");
                    a = new JSONArray();
                    for (int i = 0; i < res.length(); i++) a.put(res.getJSONObject(i).getString("title"));
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
                }
                for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
            } catch (Exception e) { last = e; }
        }
        if (out.isEmpty()) throw last != null ? last : new Exception("Couldn't search Arabic Wikipedia. Check the internet.");
        return new ArrayList<>(out);
    }

    /** All article titles linked from Wikipedia:Unusual_articles (cached for 30 days). */
    static List<String> titles(Context c) throws Exception {
        File dir = new File(c.getFilesDir(), "story");
        dir.mkdirs();
        File f = new File(dir, "unusual.json");
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400000L) {
            try {
                JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                List<String> out = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
                if (out.size() > 100) return out;
            } catch (Exception ignored) { }
        }
        List<String> out = new ArrayList<>();
        String cont = "";
        for (int page = 0; page < 8; page++) {
            JSONObject j = api("action=query&titles=" + URLEncoder.encode("Wikipedia:Unusual articles", "UTF-8")
                    + "&prop=links&plnamespace=0&pllimit=max" + (cont.isEmpty() ? "" : "&plcontinue=" + URLEncoder.encode(cont, "UTF-8")));
            JSONArray pages = j.getJSONObject("query").getJSONArray("pages");
            for (int i = 0; i < pages.length(); i++) {
                JSONArray links = pages.getJSONObject(i).optJSONArray("links");
                if (links != null) for (int k = 0; k < links.length(); k++) out.add(links.getJSONObject(k).getString("title"));
            }
            JSONObject cn = j.optJSONObject("continue");
            if (cn == null) break;
            cont = cn.optString("plcontinue", "");
            if (cont.isEmpty()) break;
        }
        if (out.size() < 50) throw new Exception("Could not load the list of strange stories. Check the internet and try again.");
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(new JSONArray(out).toString().getBytes(StandardCharsets.UTF_8)); }
        return out;
    }

    static long todaySeed() {
        java.util.Calendar k = java.util.Calendar.getInstance();
        return k.get(java.util.Calendar.YEAR) * 1000L + k.get(java.util.Calendar.DAY_OF_YEAR);
    }

    /** Picks a story (today's, or a random one), reads its article and writes the narration. */
    static Poem prepare(Context c, String lang, boolean today) throws Exception {
        if (Prefs.s(c, Prefs.GEM_KEY).isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        if (lang.equals("ar")) return prepareArab(c, today);
        List<String> all = new ArrayList<>(titles(c));
        List<String> used = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.STORY_USED, "").split("\n")));
        all.removeAll(used);
        if (all.isEmpty()) throw new Exception("You've used every story in the list. Clear the story history to start again.");
        Random r = today ? new Random(todaySeed()) : new Random();
        Collections.shuffle(all, r);
        List<String> batch = all.subList(0, Math.min(60, all.size()));

        String pickPrompt = "From these Wikipedia article titles, choose up to 6 that are a REAL strange, surprising or bizarre "
            + "EVENT or INCIDENT that actually happened (something with a story: a flood of beer, a dancing plague, a bizarre "
            + "accident, a strange war, a weird record or mystery). Skip places, people biographies, animals, words, numbers and products "
            + "unless they are mainly about one strange event. They must be advertiser-friendly for YouTube: skip anything centred "
            + "on gore, many deaths, sexual content, abuse, suicide, terrorism or crimes against children. Order them from most "
            + "fascinating to least. Titles:\n" + new JSONArray(batch).toString()
            + "\nReturn ONLY JSON: {\"picks\": [exact titles]}";
        JSONObject pj = gemini(c, pickPrompt, 0.4);
        JSONArray picks = pj.optJSONArray("picks");
        List<String> order = new ArrayList<>();
        if (picks != null) for (int i = 0; i < picks.length(); i++) if (batch.contains(picks.optString(i))) order.add(picks.optString(i));
        if (order.isEmpty()) order.addAll(batch.subList(0, Math.min(5, batch.size())));

        for (String title : order) {
            JSONObject page = article(title);
            if (page == null) continue;
            String text = page.optString("extract", "");
            if (text.length() < 700) continue;
            if (text.length() > 7000) text = text.substring(0, 7000);
            Poem p = write(c, lang, page.optString("title", title), text);
            if (p == null) continue;
            p.sourceUrl = page.optString("fullurl", "https://en.wikipedia.org/wiki/" + title.replace(' ', '_'));
            return p;
        }
        throw new Exception("Couldn't find a suitable story right now. Try “Another story”.");
    }

    private static Poem prepareArab(Context c, boolean today) throws Exception {
        Random r = today ? new Random(todaySeed()) : new Random();
        List<String> all = arabTitles(c, r);
        all.removeAll(Arrays.asList(Prefs.s(c, Prefs.STORY_USED, "").split("\n")));
        if (all.isEmpty()) {
            if (today) return prepareArab(c, false);
            throw new Exception("No new Arab story in this search. Tap “Another story”.");
        }
        Collections.shuffle(all, r);
        List<String> batch = all.subList(0, Math.min(80, all.size()));
        String pickPrompt = "These are Arabic Wikipedia article titles. Choose up to 6 that are an ARAB story: a REAL strange, "
            + "surprising or bizarre EVENT or INCIDENT that actually happened in the Arab world or in Arab/Islamic history "
            + "(Egypt, the Levant, Iraq, the Gulf and Arabian Peninsula, Yemen, North Africa, Sudan, al-Andalus...), or with Arabs "
            + "at its centre — e.g. a strange flood or accident, a mysterious disappearance, an odd trial, a famous trick, an "
            + "amazing discovery or survival, a curious episode of the Abbasid, Fatimid or Mamluk era. NOT events of other "
            + "countries, not people biographies, places, books, films, sports or general topics unless the article is mainly "
            + "about one strange event. Advertiser-friendly for YouTube: skip anything centred on gore, many deaths, sexual "
            + "content, abuse, suicide, terrorism, wars of today or sectarian/political disputes. Order them from most "
            + "fascinating to least. Titles:\n" + new JSONArray(batch).toString()
            + "\nReturn ONLY JSON: {\"picks\": [exact titles]}";
        JSONObject pj = gemini(c, pickPrompt, 0.4);
        JSONArray picks = pj.optJSONArray("picks");
        List<String> order = new ArrayList<>();
        if (picks != null) for (int i = 0; i < picks.length(); i++) if (batch.contains(picks.optString(i))) order.add(picks.optString(i));
        if (order.isEmpty()) throw new Exception("No Arab story found in this search. Tap “Another story”.");
        for (String title : order) {
            JSONObject page = article(AR, title);
            if (page == null) continue;
            String text = page.optString("extract", "");
            if (text.length() < 500) continue;
            if (text.length() > 7000) text = text.substring(0, 7000);
            Poem p = write(c, "ar", page.optString("title", title), text);
            if (p == null) continue;
            p.sourceUrl = page.optString("fullurl", "https://ar.wikipedia.org/wiki/" + title.replace(' ', '_'));
            if (!p.sourceUrl.contains(AR)) p.sourceUrl = "https://ar.wikipedia.org/wiki/" + title.replace(' ', '_');
            return p;
        }
        throw new Exception("Couldn't find a suitable Arab story right now. Try “Another story”.");
    }

    private static JSONObject article(String title) throws Exception { return article(EN, title); }

    private static JSONObject article(String host, String title) throws Exception {
        JSONObject j = api(host, "action=query&redirects=1&prop=extracts%7Cinfo&explaintext=1&exsectionformat=plain&inprop=url&titles="
                + URLEncoder.encode(title, "UTF-8"));
        JSONArray pages = j.getJSONObject("query").optJSONArray("pages");
        if (pages == null || pages.length() == 0 || pages.getJSONObject(0).optBoolean("missing")) return null;
        return pages.getJSONObject(0);
    }

    /** Writes the narration from the article text only. Returns null if the story isn't advertiser-friendly. */
    static Poem write(Context c, String lang, String title, String text) throws Exception {
        boolean ar = lang.equals("ar");
        String prompt = "Write a YouTube Short narration about this real event, using ONLY facts stated in the Wikipedia text below. "
            + "Never invent names, numbers, dates, quotes or details; if something is uncertain in the text, say so.\n"
            + "Language: " + (ar ? "Arabic (clear Modern Standard Arabic, fully diacritized with تشكيل so a voice reads it correctly)" : "English (simple, vivid)") + ".\n"
            + (ar ? "The story is from Arabic Wikipedia and is an Arab story: tell it as it is, keeping its Arabic names and places.\n" : "")
            + "Article: " + title + "\n---\n" + text + "\n---\n"
            + "Return ONLY a JSON object:\n"
            + "\"name\": a short name for the event in " + (ar ? "Arabic" : "English") + " (max 40 characters).\n"
            + "\"script\": the narration, " + (ar ? "110 to 150" : "120 to 160") + " words. First sentence is a strong hook that makes "
            + "people stay; then tell what happened in order; end with one short line that leaves the viewer amazed or asks them a question.\n"
            + "\"title\": YouTube title in " + (ar ? "Arabic" : "English") + ", max 70 characters, intriguing but honest (no false claims).\n"
            + "\"description\": 2 or 3 short lines in " + (ar ? "Arabic" : "English") + ", then a line: " + (ar ? "المصدر: ويكيبيديا — " : "Source: Wikipedia — ") + title + " (CC BY-SA 4.0)\n"
            + "\"hashtags\": 3 to 5 hashtags in " + (ar ? "Arabic" : "English") + " without # and without spaces.\n"
            + "\"image_queries\": 4 short English search phrases to find REAL photos or old illustrations of this exact event on "
            + "Wikimedia Commons: the event itself, the place and year, the main objects or buildings involved (e.g. \"Boston molasses disaster 1919\", "
            + "\"molasses tank Boston\").\n"
            + "\"ad_safe\": false if the story is mainly about gore, many deaths, sexual content, abuse, suicide or terrorism; otherwise true.\n"
            + "\"ad_issue\": short reason if ad_safe is false, else \"\".";
        JSONObject j = gemini(c, prompt, 0.5);
        if (!j.optBoolean("ad_safe", true)) return null;
        Poem p = new Poem();
        p.story = true;
        p.lang = ar ? "ar" : "en";
        p.sourceTitle = title;
        p.sourceText = text;
        p.poet = j.optString("name", title).trim();
        p.era = ar ? "قصص غريبة حدثت فعلاً" : "Strange but true";
        p.meaning = j.optString("script", "").trim();
        p.title = j.optString("title", "").trim();
        p.description = j.optString("description", "").trim();
        if (!p.description.contains("Wikipedia") && !p.description.contains("ويكيبيديا"))
            p.description += (ar ? "\nالمصدر: ويكيبيديا — " : "\nSource: Wikipedia — ") + title + " (CC BY-SA 4.0)";
        JSONArray ht = j.optJSONArray("hashtags");
        if (ht != null) for (int i = 0; i < ht.length() && p.tags.size() < 5; i++) {
            String x = ht.optString(i, "").replace("#", "").trim().replaceAll("\\s+", "_");
            if (!x.isEmpty()) p.tags.add(x);
        }
        JSONArray iq = j.optJSONArray("image_queries");
        if (iq != null) for (int i = 0; i < iq.length() && p.imageQueries.size() < 5; i++) {
            String q = iq.optString(i, "").trim();
            if (!q.isEmpty()) p.imageQueries.add(q);
        }
        p.imageQueries.add(title);
        p.checked = true;
        return p;
    }

    static void markUsed(Context c, String title) {
        List<String> used = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.STORY_USED, "").split("\n")));
        if (!used.contains(title)) used.add(title);
        while (used.size() > 3000) used.remove(0);
        Prefs.put(c, Prefs.STORY_USED, android.text.TextUtils.join("\n", used));
    }

    /**
     * Up to 5 pictures that belong to the story: the article's own main image and pictures, then Wikimedia Commons
     * searches for the event, its place and objects (queries written with the script). All credited.
     */
    static List<Nature.Photo> images(Context c, Poem p, int max) {
        List<Nature.Photo> out = new ArrayList<>();
        List<String> files = new ArrayList<>();
        try {
            JSONObject j = api(host(p), "action=query&redirects=1&prop=pageimages%7Cimages&piprop=name&imlimit=60&titles="
                    + URLEncoder.encode(p.sourceTitle, "UTF-8"));
            JSONObject pg = j.getJSONObject("query").getJSONArray("pages").getJSONObject(0);
            String main = pg.optString("pageimage", "");
            if (!main.isEmpty()) files.add("File:" + main.replace('_', ' '));
            JSONArray ims = pg.optJSONArray("images");
            if (ims != null) for (int i = 0; i < ims.length(); i++) {
                String t = ims.getJSONObject(i).getString("title");
                if (photoLike(t) && !files.contains(t)) files.add(t);
            }
        } catch (Exception ignored) { }
        List<JSONObject> infos = new ArrayList<>();
        try { if (!files.isEmpty()) infos.addAll(fileInfo(files.subList(0, Math.min(25, files.size())), host(p))); } catch (Exception ignored) { }

        List<String> queries = new ArrayList<>(p.imageQueries);
        if (queries.isEmpty()) queries.add(p.sourceTitle);
        for (String q : queries) {
            if (infos.size() >= 14) break;
            try {
                JSONObject j = new JSONObject(new String(Net.get("https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2"
                        + "&generator=search&gsrnamespace=6&gsrlimit=8&gsrsearch=" + URLEncoder.encode(q + " filetype:bitmap", "UTF-8")
                        + "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata&iiurlwidth=1920&iiextmetadatafilter=Artist%7CLicenseShortName", ua()),
                        StandardCharsets.UTF_8));
                JSONObject qq = j.optJSONObject("query");
                JSONArray pages = qq == null ? null : qq.optJSONArray("pages");
                if (pages == null) continue;
                List<JSONObject> found = new ArrayList<>();
                for (int i = 0; i < pages.length(); i++) {
                    JSONObject pg = pages.getJSONObject(i);
                    if (photoLike(pg.optString("title"))) found.add(pg);
                }
                found.sort((x, y) -> Integer.compare(x.optInt("index", 99), y.optInt("index", 99)));   // best match first
                infos.addAll(found.subList(0, Math.min(3, found.size())));
            } catch (Exception ignored) { }
        }

        File dir = new File(c.getCacheDir(), "story-img");
        dir.mkdirs();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (JSONObject pg : infos) {
            if (out.size() >= max) break;
            try {
                JSONArray ii = pg.optJSONArray("imageinfo");
                if (ii == null || ii.length() == 0) continue;
                JSONObject inf = ii.getJSONObject(0);
                if (inf.optInt("width") < 480 || inf.optInt("height") < 360) continue;
                String url = inf.optInt("width") > 1920 ? inf.optString("thumburl", inf.optString("url")) : inf.optString("url");
                if (!seen.add(url)) continue;
                File f = new File(dir, Util.sha1(url) + ".jpg");
                if (!f.exists() || f.length() < 1000) {
                    byte[] d = Net.get(url, ua());
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(d); }
                }
                Nature.Photo ph = new Nature.Photo();
                ph.bitmap = Nature.load(f);
                if (ph.bitmap == null) continue;
                JSONObject md = inf.optJSONObject("extmetadata");
                String artist = "", lic = "";
                if (md != null) {
                    JSONObject a = md.optJSONObject("Artist");
                    if (a != null) artist = android.text.Html.fromHtml(a.optString("value"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
                    JSONObject l = md.optJSONObject("LicenseShortName");
                    if (l != null) lic = l.optString("value").trim();
                }
                if (artist.length() > 50) artist = artist.substring(0, 50);
                ph.photographer = (artist.isEmpty() ? "Wikimedia Commons" : artist) + (lic.isEmpty() ? "" : " (" + lic + ")");
                out.add(ph);
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static boolean photoLike(String title) {
        String low = title.toLowerCase();
        if (!(low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png") || low.endsWith(".webp"))) return false;
        return !low.matches(".*(logo|icon|flag of|coat of arms|map|locator|symbol|signature|seal of|commons-|wiki|edit-|question_book|ambox|disambig).*");
    }

    /** "File:x.jpg" and "ملف:x.jpg" are the same file. */
    private static String noNs(String t) { int i = t.indexOf(':'); return (i < 0 ? t : t.substring(i + 1)).replace('_', ' ').trim(); }

    private static List<JSONObject> fileInfo(List<String> files, String host) throws Exception {
        List<JSONObject> out = new ArrayList<>();
        JSONObject info = new JSONObject(new String(Net.get("https://" + host + "/w/api.php?format=json&formatversion=2&action=query"
                + "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata&iiurlwidth=1920&iiextmetadatafilter=Artist%7CLicenseShortName&titles="
                + URLEncoder.encode(android.text.TextUtils.join("|", files), "UTF-8"), ua()), StandardCharsets.UTF_8));
        JSONArray ip = info.getJSONObject("query").getJSONArray("pages");
        // keep the article's order (main image first)
        for (String f : files)
            for (int i = 0; i < ip.length(); i++)
                if (noNs(ip.getJSONObject(i).optString("title")).equalsIgnoreCase(noNs(f))) { out.add(ip.getJSONObject(i)); break; }
        return out;
    }

    /** Short subtitle-sized parts (one sentence or about 14 words each). */
    static List<String> parts(String text) {
        List<String> out = new ArrayList<>();
        for (String sentence : text.trim().split("(?<=[.!?؟؛])\\s+")) {
            String[] w = sentence.trim().split("\\s+");
            if (w.length == 0 || w[0].isEmpty()) continue;
            int n = (int) Math.ceil(w.length / 14.0);
            int per = (int) Math.ceil(w.length / (double) n);
            for (int i = 0; i < w.length; i += per) {
                StringBuilder b = new StringBuilder();
                for (int k = i; k < Math.min(w.length, i + per); k++) { if (b.length() > 0) b.append(' '); b.append(w[k]); }
                out.add(b.toString());
            }
        }
        return out;
    }

    // ---------------- Gemini text helper (with busy retries and model fallbacks)
    static JSONObject gemini(Context c, String prompt, double temp) throws Exception {
        return Gem.json(c, prompt, temp, false);
    }
}
