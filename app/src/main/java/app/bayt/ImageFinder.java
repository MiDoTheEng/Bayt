package app.bayt;

import android.content.Context;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Photos for quote videos, the same way as in Reel: free-licence images from Openverse (which includes Wikimedia
 * Commons), then Commons directly. Only CC0, public domain and CC BY (all allow commercial use, credit only) are used;
 * the credit goes into the video description automatically.
 */
final class ImageFinder {
    static final String OWN_PHOTO = "Your own photo";

    /** A photo the person uploaded: it is theirs, so it never goes in the description. */
    static boolean own(String credit) { return credit == null || credit.trim().isEmpty() || credit.trim().equals(OWN_PHOTO); }

    static final class Cand {
        String url = "", thumb = "", credit = "";

        JSONObject json() {
            try { return new JSONObject().put("u", url).put("t", thumb).put("c", credit); } catch (Exception e) { return new JSONObject(); }
        }

        static Cand of(JSONObject o) {
            Cand c = new Cand();
            c.url = o.optString("u");
            c.thumb = o.optString("t");
            c.credit = o.optString("c");
            return c;
        }
    }

    static volatile String lastError = "";

    private ImageFinder() {}

    private static Map<String, String> ua() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", Story.UA);
        return h;
    }

    /** Portrait (people who died long ago), then old art of their era, then photos matching the quote's mood. */
    static List<Cand> findQuote(String portraitQ, String eraQ, String themeQ) {
        List<Cand> out = new ArrayList<>();
        HashSet<String> used = new HashSet<>();
        String[] qs = {portraitQ, eraQ, themeQ};
        int[] limit = {2, 4, 3};
        for (int k = 0; k < 3; k++) {
            if (qs[k] == null || qs[k].isEmpty()) continue;
            try {
                int added = 0;
                for (Cand cd : search(qs[k], used)) {
                    if (added >= limit[k]) break;
                    out.add(cd);
                    used.add(cd.url);
                    added++;
                }
            } catch (Exception ignored) { }
            try { Thread.sleep(250); } catch (InterruptedException ie) { break; }
        }
        return out;
    }

    /** Photos from the person's own search words. */
    static List<Cand> findWith(String query) {
        try { return search(query, new HashSet<>()); } catch (Exception e) { lastError = String.valueOf(e.getMessage()); return new ArrayList<>(); }
    }

    /** Openverse first; if it fails or finds nothing, Wikimedia Commons directly. */
    private static List<Cand> search(String q, HashSet<String> used) throws Exception {
        lastError = "";
        List<Cand> r = new ArrayList<>();
        try { r = openverse(q, used); }
        catch (Exception e) { lastError = "Openverse: " + e.getMessage(); }
        if (!r.isEmpty()) return r;
        try { r = commons(q, used); if (!r.isEmpty()) lastError = ""; }
        catch (Exception e) { lastError += " Commons: " + e.getMessage(); }
        return r;
    }

    private static List<Cand> commons(String q, HashSet<String> used) throws Exception {
        String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6&gsrlimit=25"
                + "&gsrsearch=" + URLEncoder.encode(q + " filetype:bitmap", "UTF-8")
                + "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata&iiurlwidth=1280";
        JSONObject j = new JSONObject(new String(Net.get(url, ua()), StandardCharsets.UTF_8));
        JSONObject pages = j.optJSONObject("query") == null ? null : j.getJSONObject("query").optJSONObject("pages");
        List<Cand> out = new ArrayList<>();
        if (pages == null) return out;
        java.util.Iterator<String> it = pages.keys();
        while (it.hasNext() && out.size() < 6) {
            JSONObject pg = pages.optJSONObject(it.next());
            JSONArray ii = pg == null ? null : pg.optJSONArray("imageinfo");
            if (ii == null || ii.length() == 0) continue;
            JSONObject info = ii.optJSONObject(0);
            if (info == null) continue;
            int w = info.optInt("width", 0), h = info.optInt("height", 0);
            if (w < 900 || h < 600) continue;
            JSONObject meta = info.optJSONObject("extmetadata");
            String lic = meta == null || meta.optJSONObject("LicenseShortName") == null ? "" : meta.getJSONObject("LicenseShortName").optString("value", "");
            String low = lic.toLowerCase(Locale.US);
            boolean ok = low.equals("cc0") || low.startsWith("cc0") || low.contains("public domain") || low.equals("pd")
                    || (low.startsWith("cc by") && !low.contains("sa") && !low.contains("nc") && !low.contains("nd"));
            if (!ok) continue;
            String u = info.optString("thumburl", info.optString("url", ""));
            if (u.isEmpty() || used.contains(u)) continue;
            String artist = meta.optJSONObject("Artist") == null ? "" : meta.getJSONObject("Artist").optString("value", "").replaceAll("<[^>]*>", "").trim();
            if (artist.length() > 60) artist = artist.substring(0, 60);
            String title = pg.optString("title", "").replaceFirst("^File:", "").replaceAll("\\.[A-Za-z]{3,4}$", "");
            if (title.length() > 80) title = title.substring(0, 80);
            Cand cd = new Cand();
            cd.url = u;
            cd.thumb = u;
            cd.credit = "“" + title + "”" + (artist.isEmpty() ? "" : " by " + artist) + " — " + lic + " — " + info.optString("descriptionurl", "");
            out.add(cd);
        }
        return out;
    }

    private static List<Cand> openverse(String q, HashSet<String> used) throws Exception {
        String url = "https://api.openverse.org/v1/images/?q=" + URLEncoder.encode(q, "UTF-8")
                + "&license=cc0,pdm,by&mature=false&page_size=20";
        JSONObject j = new JSONObject(new String(Net.get(url, ua()), StandardCharsets.UTF_8));
        JSONArray rs = j.optJSONArray("results");
        List<Cand> out = new ArrayList<>();
        if (rs == null) return out;
        for (int i = 0; i < rs.length() && out.size() < 6; i++) {
            JSONObject o = rs.optJSONObject(i);
            if (o == null) continue;
            String u = o.optString("url", "");
            if (u.isEmpty() || used.contains(u)) continue;
            int w = o.optInt("width", 0), h = o.optInt("height", 0);
            if (w > 0 && (w < 900 || h < 600)) continue;
            Cand cd = new Cand();
            cd.url = u;
            cd.thumb = o.optString("thumbnail", "");
            cd.credit = credit(o);
            out.add(cd);
        }
        return out;
    }

    private static String credit(JSONObject o) {
        String title = o.optString("title", "").trim();
        if (title.length() > 80) title = title.substring(0, 80);
        String by = o.optString("creator", "").trim();
        String lic = o.optString("license", "").toLowerCase(Locale.US);
        String ver = o.optString("license_version", "").trim();
        String name;
        if (lic.equals("cc0")) name = "CC0";
        else if (lic.equals("pdm")) name = "Public Domain";
        else name = "CC " + lic.toUpperCase(Locale.US) + (ver.isEmpty() ? "" : " " + ver);
        String page = o.optString("foreign_landing_url", "");
        StringBuilder b = new StringBuilder(title.isEmpty() ? "Photo" : "“" + title + "”");
        if (!by.isEmpty()) b.append(" by ").append(by);
        b.append(" — ").append(name);
        if (!page.isEmpty()) b.append(" — ").append(page);
        return b.toString();
    }

    /** Downloads the photo (or its preview if the original fails). Returns the file or null. A local path is used as is. */
    static File fetch(Context c, Cand cd) {
        if (cd.url.startsWith("/")) { File own = new File(cd.url); return own.exists() && decodable(own) ? own : null; }
        File dir = new File(c.getCacheDir(), "img");
        dir.mkdirs();
        File f = new File(dir, Util.sha1(cd.url) + ".img");
        if (f.exists() && f.length() > 1000 && decodable(f)) return f;
        for (String u : new String[]{cd.url, cd.thumb}) {
            if (u == null || u.isEmpty()) continue;
            try {
                byte[] b = Net.get(u, ua());
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(b, 0, b.length, o);
                if (o.outWidth <= 0) continue;
                try (FileOutputStream out = new FileOutputStream(f)) { out.write(b); }
                return f;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static boolean decodable(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        return o.outWidth > 0;
    }
}
