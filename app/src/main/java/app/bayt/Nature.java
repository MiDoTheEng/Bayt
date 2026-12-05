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

    static Photo fetch(Context c, Random r) throws Exception {
        String key = Prefs.s(c, Prefs.PEXELS_KEY);
        if (key.isEmpty()) throw new Exception("No Pexels key");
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
            ph.photographer = p.optString("photographer", "");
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
    private static Bitmap load(File f) {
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
