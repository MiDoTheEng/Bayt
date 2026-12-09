package app.bayt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Real nature photos (Pexels, free licence) for Quran backgrounds — a different one every video. */
final class Nature {
    static final class Photo {
        Bitmap bitmap;
        String photographer = "", page = "";
        boolean snowy;
    }

    // landscapes only: no people, no animals
    static final String[] QUERIES = {
        "misty mountains", "mountain landscape sunrise", "foggy forest", "ocean sunset", "calm sea horizon",
        "desert dunes", "waterfall", "starry night sky", "milky way mountains", "clouds above mountains",
        "lake reflection mountains", "autumn forest", "snowy mountains", "green valley", "sea waves rocks",
        "sunrise over sea", "canyon landscape", "river in forest", "moon night sky", "golden hour field",
        "rain forest mist", "aurora sky", "cliffs ocean", "pine forest fog"};

    private Nature() {}

    // Wikimedia Commons "Featured pictures" — the community's finest photos; free, no key needed
    static final String[] CATEGORIES = {
        // pure nature only (categories like "landscapes" or "islands" often show villages and churches)
        "Featured pictures of mountains", "Featured pictures of coasts", "Featured pictures of volcanoes",
        "Featured pictures of waterfalls", "Featured pictures of deserts", "Featured pictures of lakes",
        "Featured pictures of forests", "Featured pictures of sunsets", "Featured pictures of clouds"};
    static final String UA = "Bayt/1.4 (https://github.com/MiDoTheEng/bayt; Android video app)";
    private static final String NO_LIFE = ".*\\b(man|woman|men|women|person|people|girl|boy|child|children|bird|birds|animal|dog|cat|horse|horses|cow|cows|sheep|goat|deer|couple|hiker|hikers|portrait|statue|church|churches|cathedral|chapel|abbey|monastery|basilica|kirche|kirk|iglesia|eglise|église|chiesa|igreja|kerk|kosciol|kościół|minster|steeple|belfry|cross|crucifix|temple|shrine|pagoda|buddha|stupa|monk|mosque|tower|towers|castle|palace|village|town|city|street|market|crowd|festival|house|houses|cemetery|grave)\\b.*";

    static Photo fetch(Context c, Random r) throws Exception {
        String key = Prefs.s(c, Prefs.PEXELS_KEY);
        if (key.isEmpty()) return fetchCommons(c, r);
        try { return fetchPexels(c, r, key); } catch (Exception e) { return fetchCommons(c, r); }
    }

    static Photo fetchCommons(Context c, Random r) throws Exception {
        List<String> recent = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.NATURE_RECENT, "").split(",")));
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", UA);
        for (int attempt = 0; attempt < 4; attempt++) {
            String cat = CATEGORIES[r.nextInt(CATEGORIES.length)];
            JSONArray list = commonsList(c, cat, h);
            List<JSONObject> ok = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject p = list.optJSONObject(i);
                if (p == null) continue;
                String title = p.optString("title").toLowerCase();
                if (recent.contains("c" + p.optLong("id"))) continue;
                if (title.matches(NO_LIFE)) continue;
                if (!(title.endsWith(".jpg") || title.endsWith(".jpeg"))) continue;
                double ar = p.optDouble("w", 1) / Math.max(1, p.optDouble("h", 1));
                if (ar < 0.45 || ar > 2.1) continue;          // skip extreme panoramas
                String lic = p.optString("license").toUpperCase();
                if (lic.contains("NC") || lic.contains("ND")) continue;
                ok.add(p);
            }
            if (ok.isEmpty()) continue;
            JSONObject p = ok.get(r.nextInt(ok.size()));
            File dir = new File(c.getCacheDir(), "nature");
            dir.mkdirs();
            File f = new File(dir, "c" + p.optLong("id") + ".jpg");
            if (!f.exists() || f.length() < 1000) {
                byte[] data = Net.get(p.getString("img"), h);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
            }
            Bitmap bm = load(f);
            if (bm == null) continue;
            Photo ph = new Photo();
            ph.bitmap = bm;
            String artist = p.optString("artist");
            String lic = p.optString("license");
            ph.photographer = (artist.isEmpty() ? "Wikimedia Commons" : artist) + (lic.isEmpty() ? "" : " (" + lic + ")") + " — Wikimedia Commons";
            ph.page = "https://commons.wikimedia.org/wiki/" + p.optString("title").replace(' ', '_');
            ph.snowy = p.optString("title").toLowerCase().matches(".*(snow|winter|glacier|alps).*");
            recent.add("c" + p.optLong("id"));
            while (recent.size() > 300) recent.remove(0);
            Prefs.put(c, Prefs.NATURE_RECENT, android.text.TextUtils.join(",", recent));
            return ph;
        }
        throw new Exception("No suitable nature photo found");
    }

    /** The files of one category (cached for a week): id, title, size, image URL (max 3840 px wide), artist, licence. */
    private static JSONArray commonsList(Context c, String cat, Map<String, String> h) throws Exception {
        File dir = new File(c.getFilesDir(), "nature-lists");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(cat) + ".json");
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 86400000L) {
            try { return new JSONArray(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)); } catch (Exception ignored) { }
        }
        String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2"
                + "&generator=categorymembers&gcmtype=file&gcmlimit=200&gcmtitle=" + java.net.URLEncoder.encode("Category:" + cat, "UTF-8")
                + "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata&iiurlwidth=3840"
                + "&iiextmetadatafilter=Artist%7CLicenseShortName";
        JSONObject j = new JSONObject(new String(Net.get(url, h), StandardCharsets.UTF_8));
        JSONArray out = new JSONArray();
        JSONObject q = j.optJSONObject("query");
        JSONArray pages = q == null ? null : q.optJSONArray("pages");
        if (pages != null) for (int i = 0; i < pages.length(); i++) {
            JSONObject pg = pages.optJSONObject(i);
            if (pg == null) continue;
            JSONArray ii = pg.optJSONArray("imageinfo");
            if (ii == null || ii.length() == 0) continue;
            JSONObject inf = ii.getJSONObject(0);
            JSONObject md = inf.optJSONObject("extmetadata");
            String artist = "", lic = "";
            if (md != null) {
                JSONObject a = md.optJSONObject("Artist");
                if (a != null) artist = android.text.Html.fromHtml(a.optString("value"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
                JSONObject l = md.optJSONObject("LicenseShortName");
                if (l != null) lic = l.optString("value").trim();
            }
            if (artist.length() > 60) artist = artist.substring(0, 60);
            out.put(new JSONObject()
                    .put("id", pg.optLong("pageid"))
                    .put("title", pg.optString("title"))
                    .put("w", inf.optInt("width"))
                    .put("h", inf.optInt("height"))
                    // standard 3840 px thumbnail; smaller originals are used as they are
                    .put("img", inf.optInt("width") > 3840 ? inf.optString("thumburl", inf.optString("url")) : inf.optString("url"))
                    .put("artist", artist)
                    .put("license", lic));
        }
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(out.toString().getBytes(StandardCharsets.UTF_8)); }
        return out;
    }

    static Photo fetchPexels(Context c, Random r, String key) throws Exception {
        List<String> recent = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.NATURE_RECENT, "").split(",")));
        Map<String, String> h = new HashMap<>();
        h.put("Authorization", key);
        for (int attempt = 0; attempt < 3; attempt++) {
            String q = QUERIES[r.nextInt(QUERIES.length)];
            String url = "https://api.pexels.com/v1/search?orientation=portrait&size=large&per_page=40&page=" + (1 + r.nextInt(4))
                    + "&query=" + java.net.URLEncoder.encode(q, "UTF-8");
            JSONObject j = new JSONObject(new String(Net.get(url, h), StandardCharsets.UTF_8));
            JSONArray photos = j.optJSONArray("photos");
            if (photos == null || photos.length() == 0) continue;
            List<JSONObject> fresh = new ArrayList<>();
            for (int i = 0; i < photos.length(); i++) {
                JSONObject p = photos.optJSONObject(i);
                if (p == null) continue;
                String alt = p.optString("alt", "").toLowerCase();
                if (alt.matches(".*\\b(man|woman|men|women|person|people|girl|boy|child|bird|animal|dog|cat|horse|deer|couple|hiker|silhouette)\\b.*")) continue;
                if (!recent.contains(String.valueOf(p.optLong("id")))) fresh.add(p);
            }
            if (fresh.isEmpty()) continue;
            JSONObject p = fresh.get(r.nextInt(fresh.size()));
            String id = String.valueOf(p.optLong("id"));
            JSONObject src = p.getJSONObject("src");
            String img = src.optString("original", src.optString("large2x"));
            img += (img.contains("?") ? "&" : "?") + "auto=compress&cs=tinysrgb&fit=crop&w=1350&h=2400";
            File dir = new File(c.getCacheDir(), "nature");
            dir.mkdirs();
            File f = new File(dir, id + ".jpg");
            if (!f.exists() || f.length() < 1000) {
                byte[] data = Net.get(img, new HashMap<>());
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
            }
            Bitmap bm = load(f);
            if (bm == null) continue;
            Photo ph = new Photo();
            ph.bitmap = bm;
            ph.photographer = p.optString("photographer", "Pexels") + " — Pexels";
            ph.page = p.optString("url", "");
            ph.snowy = q.contains("snow");
            recent.add(id);
            while (recent.size() > 300) recent.remove(0);
            Prefs.put(c, Prefs.NATURE_RECENT, android.text.TextUtils.join(",", recent));
            return ph;
        }
        throw new Exception("No suitable nature photo found");
    }

    /** Decodes and centre-crops to a 9:16 bitmap a bit larger than the video, for the slow zoom. */
    static Bitmap load(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0) return null;
        int tw = 1300, th = 2311;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= tw && o.outHeight / (sample * 2) >= th) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (src == null) return null;
        float scale = Math.max((float) tw / src.getWidth(), (float) th / src.getHeight());
        int cw = Math.round(tw / scale), ch = Math.round(th / scale);
        int cx = (src.getWidth() - cw) / 2, cy = (src.getHeight() - ch) / 2;
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(src, new Rect(cx, cy, cx + cw, cy + ch), new Rect(0, 0, tw, th), new Paint(Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        return out;
    }
}
