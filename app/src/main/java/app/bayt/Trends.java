package app.bayt;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Who is trending right now — free, no API key, no AI, no Gemini quota.
 *
 * 1. Wikipedia's most-read pages of the last 2 days (Wikimedia pageviews API).
 * 2. Wikidata keeps only real people who are quotable (they have a Wikiquote page, or for Arabs: writers, poets, thinkers).
 *    Living politicians and convicted people are dropped (hot politics / crime limit ads).
 * 3. The 3 most-read are returned. Cached for 6 hours; runs only when you tap the button.
 *
 * mode: "en" = English quotes, "ar" = Arabic quotes (anyone famous), "arab" = famous Arabs only (Bayt),
 *       "football" = players and coaches, Arabic + English Wikipedia together (Kora).
 */
final class Trends {
    static final class Person {
        String name = "", about = "", qid = "";
        long views;
        boolean diedRecently;
    }

    private static final String UA = "TrendingQuotes/1.0 (Android app; github.com/MiDoTheEng)";
    private static final long CACHE_MS = 6L * 3600 * 1000;

    private Trends() {}

    static List<Person> top3(Context c, String mode, boolean fresh) throws Exception {
        SharedPreferences sp = c.getSharedPreferences("trends", Context.MODE_PRIVATE);
        if (!fresh && System.currentTimeMillis() - sp.getLong("t_" + mode, 0) < CACHE_MS) {
            List<Person> cached = fromJson(sp.getString("v_" + mode, "[]"));
            if (!cached.isEmpty()) return cached;
        }
        boolean en = mode.equals("en"), football = mode.equals("football");
        String[] wikis = football ? new String[]{"ar", "en"} : new String[]{en ? "en" : "ar"};

        Map<String, Long> qidViews = new HashMap<>();   // Wikidata id → reads (summed over days and wikis)
        Map<String, String> qidTitle = new HashMap<>();
        for (String wiki : wikis) collect(wiki, qidViews, qidTitle);
        if (qidViews.isEmpty()) throw new Exception("Wikipedia's trending list is not available right now. Try again later.");
        Map<String, String> qidOf = qidTitle;

        // keep quotable people (or players, for football) — one small Wikidata query
        StringBuilder vals = new StringBuilder();
        for (String id : qidOf.keySet()) vals.append(" wd:").append(id);
        String lang = en ? "en" : "ar";
        String quotable = football
                ? "?item wdt:P106 ?job . VALUES ?job { wd:Q937857 wd:Q628099 }"   // footballer, football manager
                : mode.equals("arab")
                ? "{ ?wq schema:about ?item ; schema:isPartOf ?site . VALUES ?site { <https://ar.wikiquote.org/> <https://en.wikiquote.org/> } }"
                  + " UNION { ?item wdt:P106 ?job . VALUES ?job { wd:Q36180 wd:Q49757 wd:Q4964182 wd:Q6625963 wd:Q1234713 wd:Q1622272 wd:Q11774202 wd:Q482980 wd:Q1930187 } }"
                : "?wq schema:about ?item ; schema:isPartOf ?site . VALUES ?site { <https://en.wikiquote.org/>"
                  + (en ? "" : " <https://ar.wikiquote.org/>") + " }";
        String arab = mode.equals("arab")
                ? "{ ?item wdt:P1412|wdt:P103 wd:Q13955 } UNION { ?item wdt:P27 ?ctry . ?ctry wdt:P463 wd:Q7172 }"
                : "";
        String sparql = "SELECT DISTINCT ?item ?name ?nameEn ?about ?died WHERE { VALUES ?item {" + vals + " } "
                + "?item wdt:P31 wd:Q5 . " + quotable + " " + arab + " "
                + "FILTER NOT EXISTS { ?item wdt:P1399 [] } "                                       // convicted of a crime
                + "FILTER NOT EXISTS { ?item wdt:P106 wd:Q82955 . FILTER NOT EXISTS { ?item wdt:P570 [] } } "   // living politician
                + "OPTIONAL { ?item wdt:P570 ?died } "
                + "OPTIONAL { ?item rdfs:label ?name FILTER(lang(?name)='" + lang + "') } "
                + "OPTIONAL { ?item rdfs:label ?nameEn FILTER(lang(?nameEn)='en') } "
                + "OPTIONAL { ?item schema:description ?about FILTER(lang(?about)='" + lang + "') } }";
        Map<String, String> h = new HashMap<>();
        h.put("Accept", "application/sparql-results+json");
        h.put("Content-Type", "application/x-www-form-urlencoded");
        JSONArray rows = new JSONObject(post("https://query.wikidata.org/sparql", h, "format=json&query=" + enc(sparql)))
                .getJSONObject("results").getJSONArray("bindings");

        Map<String, Person> people = new LinkedHashMap<>();
        long monthAgo = System.currentTimeMillis() - 30L * 24 * 3600 * 1000;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.getJSONObject(i);
            String uri = val(r, "item");
            String id = uri.substring(uri.lastIndexOf('/') + 1);
            Person p = people.get(id);
            if (p == null) {
                p = new Person();
                p.qid = id;
                String title = qidOf.get(id);
                p.name = !val(r, "name").isEmpty() ? val(r, "name")
                        : !val(r, "nameEn").isEmpty() ? val(r, "nameEn") : title == null ? id : title.replace('_', ' ');
                p.about = val(r, "about");
                Long v = qidViews.get(id);
                p.views = v == null ? 0 : v;
                people.put(id, p);
            }
            String died = val(r, "died");
            if (died.length() >= 10) {
                try {
                    Calendar dc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                    dc.clear();
                    dc.set(Integer.parseInt(died.substring(0, 4)), Integer.parseInt(died.substring(5, 7)) - 1,
                            Integer.parseInt(died.substring(8, 10)));
                    if (dc.getTimeInMillis() > monthAgo) p.diedRecently = true;
                } catch (Exception ignored) { }
            }
        }
        List<Person> out = new ArrayList<>(people.values());
        out.sort((x, y) -> Long.compare(y.views, x.views));
        if (out.size() > 3) out = new ArrayList<>(out.subList(0, 3));
        if (out.isEmpty()) throw new Exception("No quotable person is trending right now. Try again later.");

        sp.edit().putLong("t_" + mode, System.currentTimeMillis()).putString("v_" + mode, toJson(out)).apply();
        return out;
    }

    /** Most-read pages of the last 2 ready days on one Wikipedia, mapped to Wikidata ids. */
    private static void collect(String wiki, Map<String, Long> qidViews, Map<String, String> qidTitle) throws Exception {
        Map<String, Long> views = new HashMap<>();
        int days = 0;
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        for (int back = 1; back <= 4 && days < 2; back++) {
            Calendar d = (Calendar) cal.clone();
            d.add(Calendar.DAY_OF_MONTH, -back);
            String url = String.format(Locale.US,
                    "https://wikimedia.org/api/rest_v1/metrics/pageviews/top/%s.wikipedia/all-access/%04d/%02d/%02d",
                    wiki, d.get(Calendar.YEAR), d.get(Calendar.MONTH) + 1, d.get(Calendar.DAY_OF_MONTH));
            JSONObject j;
            try { j = new JSONObject(get(url, null)); } catch (IOException e) { continue; }
            JSONArray items = j.optJSONArray("items");
            if (items == null || items.length() == 0) continue;
            JSONArray arts = items.getJSONObject(0).optJSONArray("articles");
            if (arts == null) continue;
            days++;
            for (int i = 0; i < arts.length(); i++) {
                JSONObject a = arts.getJSONObject(i);
                String t = a.optString("article");
                if (t.isEmpty() || t.contains(":") || t.equals("Main_Page") || t.equals("الصفحة_الرئيسية") || t.equals("-")) continue;
                Long old = views.get(t);
                views.put(t, (old == null ? 0 : old) + a.optLong("views"));
            }
        }
        if (views.isEmpty()) return;
        List<Map.Entry<String, Long>> ranked = new ArrayList<>(views.entrySet());
        ranked.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
        if (ranked.size() > 150) ranked = ranked.subList(0, 150);

        // article titles → Wikidata ids (50 per request)
        for (int s = 0; s < ranked.size(); s += 50) {
            StringBuilder titles = new StringBuilder();
            List<String> chunk = new ArrayList<>();
            for (int i = s; i < Math.min(s + 50, ranked.size()); i++) {
                String t = ranked.get(i).getKey();
                chunk.add(t);
                if (titles.length() > 0) titles.append('|');
                titles.append(t.replace('_', ' '));
            }
            String url = "https://" + wiki + ".wikipedia.org/w/api.php?action=query&format=json&redirects=1&prop=pageprops"
                    + "&ppprop=wikibase_item&titles=" + enc(titles.toString());
            JSONObject q = new JSONObject(get(url, null)).optJSONObject("query");
            if (q == null) continue;
            Map<String, String> follow = new HashMap<>();
            for (String key : new String[]{"normalized", "redirects"}) {
                JSONArray arr = q.optJSONArray(key);
                if (arr != null) for (int i = 0; i < arr.length(); i++)
                    follow.put(arr.getJSONObject(i).optString("from"), arr.getJSONObject(i).optString("to"));
            }
            Map<String, String> qidByTitle = new HashMap<>();
            JSONObject pages = q.optJSONObject("pages");
            if (pages != null) for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) {
                JSONObject p = pages.getJSONObject(it.next());
                JSONObject pp = p.optJSONObject("pageprops");
                if (pp != null && !pp.optString("wikibase_item").isEmpty()) qidByTitle.put(p.optString("title"), pp.optString("wikibase_item"));
            }
            for (String t : chunk) {
                String n = t.replace('_', ' ');
                for (int hop = 0; hop < 3 && follow.containsKey(n); hop++) n = follow.get(n);
                String id = qidByTitle.get(n);
                if (id == null) continue;
                Long old = qidViews.get(id);
                qidViews.put(id, (old == null ? 0 : old) + views.get(t));
                if (!qidTitle.containsKey(id)) qidTitle.put(id, t);
            }
        }
    }

    /** "1.2M reads in 2 days" style line for the list. */
    static String why(Person p) {
        String n = p.views >= 1_000_000 ? String.format(Locale.US, "%.1fM", p.views / 1e6)
                : p.views >= 1000 ? (p.views / 1000) + "K" : String.valueOf(p.views);
        return (p.diedRecently ? "Died recently · " : "") + n + " Wikipedia reads in 2 days";
    }

    static String whyAr(Person p) {
        String n = p.views >= 1_000_000 ? String.format(Locale.US, "%.1f مليون", p.views / 1e6)
                : p.views >= 1000 ? (p.views / 1000) + " ألف" : String.valueOf(p.views);
        return n + " قراءة على ويكيبيديا في آخر يومين";
    }

    // ------------------------------------------------------------------ helpers

    private static String val(JSONObject row, String k) {
        JSONObject o = row.optJSONObject(k);
        return o == null ? "" : o.optString("value", "");
    }

    private static String enc(String s) throws IOException { return URLEncoder.encode(s, "UTF-8"); }

    private static String get(String url, Map<String, String> headers) throws IOException { return post(url, headers, null); }

    /** GET when body is null, otherwise a form POST (the Wikidata query can be too long for a URL). */
    private static String post(String url, Map<String, String> headers, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", UA);
        if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                try (java.io.OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int k;
                while ((k = in.read(buf)) > 0) b.write(buf, 0, k);
            }
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static String toJson(List<Person> ps) {
        JSONArray a = new JSONArray();
        try {
            for (Person p : ps) a.put(new JSONObject().put("n", p.name).put("a", p.about).put("q", p.qid)
                    .put("v", p.views).put("d", p.diedRecently));
        } catch (Exception ignored) { }
        return a.toString();
    }

    private static List<Person> fromJson(String s) {
        List<Person> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Person p = new Person();
                p.name = o.optString("n"); p.about = o.optString("a"); p.qid = o.optString("q");
                p.views = o.optLong("v"); p.diedRecently = o.optBoolean("d");
                out.add(p);
            }
        } catch (Exception ignored) { }
        return out;
    }
}
