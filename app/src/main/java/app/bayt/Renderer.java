package app.bayt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import java.util.HashMap;
import java.util.Random;

/**
 * Draws one frame at time t: 1080x1920 for a Short, or 1920x1080 (normal YouTube video) for anything over 3 minutes.
 * Everything is drawn in code, so it is all original.
 */
final class Renderer {
    static int W = 1080, H = 1920;
    static float MAX_W = W * 0.76f;   // keep text clear of the Shorts buttons on the right
    static float CX = W * 0.48f;
    static boolean wide = false;

    /** Switch between the Shorts frame (portrait) and a normal landscape video frame. */
    static void setWide(boolean on) {
        wide = on;
        W = on ? 1920 : 1080;
        H = on ? 1080 : 1920;
        MAX_W = on ? W * 0.70f : W * 0.76f;
        CX = on ? W * 0.5f : W * 0.48f;
    }

    private final Recipe rc;
    private final Timeline tl;
    private final Poem poem;
    private final String handle;
    private final Typeface verseTf, bodyTf;
    private final float fontScale;
    private final Random rnd;

    private Bitmap base;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignette = new Paint();
    private final Paint grain = new Paint();
    private final Matrix grainM = new Matrix();
    private final Matrix m = new Matrix();
    private final Paint layerPaint = new Paint();
    private final Paint maskPaint = new Paint();
    private final HashMap<String, StaticLayout> cache = new HashMap<>();

    // background elements
    private float[][] stars, motes, blobs;
    private Bitmap blobSprite;
    private Path geoPath;
    private double[][] dunes, silk;
    private float verseSize;
    // nature photo background
    Nature.Photo photo;
    private int overlay;            // 0 mist, 1 light rays, 2 motes/snow
    private float panX, panY, zoomFrom, zoomTo;
    private float[][] mist;
    private final Paint shade = new Paint();

    Renderer(Context c, Recipe rc, Timeline tl, Poem poem, String handle) {
        this.rc = rc;
        this.tl = tl;
        this.poem = poem;
        this.handle = handle == null ? "" : handle.trim();
        this.rnd = new Random(rc.seed);
        quran = poem.isQuran() || poem.hadith;   // hadith uses the same calm layout (text + translations)
        Typeface vt = poem.hadith ? loadFont(c, "Amiri-Regular.ttf") : quran ? quranFont(c) : poem.story ? loadFont(c, "ElMessiri.ttf") : loadFont(c, rc.font);
        verseTf = vt == null ? Typeface.SERIF : vt;
        Typeface bt = loadFont(c, "Amiri-Regular.ttf");
        bodyTf = bt == null ? Typeface.SERIF : bt;
        fontScale = quran || poem.story ? 1f : scaleFor(rc.font);
        buildBackground();
        buildOverlays();
        verseSize = quran ? Q_SIZE : poem.story ? 60 : pickVerseSize();
    }

    // ---------------- Quran
    static final float Q_SIZE = 68f;
    static final int Q_MAX_LINES = 5;
    private final boolean quran;

    static Typeface quranFont(Context c) {
        try { return Typeface.createFromAsset(c.getAssets(), "quran/AmiriQuran-Regular.ttf"); } catch (Exception e) { return null; }
    }

    private static StaticLayout quranLayout(String text, Typeface tf, int color) {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setTypeface(tf);
        tp.setTextSize(Q_SIZE);
        tp.setColor(color);
        return StaticLayout.Builder.obtain(text, 0, text.length(), tp, (int) MAX_W)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.RTL)
                .setLineSpacing(0, 1.3f)
                .setIncludePad(true)
                .build();
    }

    /** Splits a long ayah into screen-sized parts (whole words, at most 5 lines each). */
    static java.util.List<String> chunk(Context c, String text) { return chunk(c, text, Q_MAX_LINES); }

    static java.util.List<String> chunk(Context c, String text, int maxLines) {
        Typeface tf = quranFont(c);
        if (tf == null) tf = Typeface.SERIF;
        java.util.List<String> out = new java.util.ArrayList<>();
        String[] w = text.trim().split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String word : w) {
            String trial = cur.length() == 0 ? word : cur + " " + word;
            if (cur.length() > 0 && quranLayout(trial, tf, 0xFFFFFFFF).getLineCount() > maxLines) {
                out.add(cur.toString());
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(trial);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        // don't leave a tiny last part: move a few words back if needed
        if (out.size() > 1) {
            String last = out.get(out.size() - 1);
            if (last.split("\\s+").length <= 2) {
                String prev = out.get(out.size() - 2);
                String[] pw = prev.split("\\s+");
                if (pw.length > 4) {
                    int move = Math.min(3, pw.length / 3);
                    StringBuilder a = new StringBuilder(), b = new StringBuilder();
                    for (int i = 0; i < pw.length - move; i++) { if (a.length() > 0) a.append(' '); a.append(pw[i]); }
                    for (int i = pw.length - move; i < pw.length; i++) { if (b.length() > 0) b.append(' '); b.append(pw[i]); }
                    out.set(out.size() - 2, a.toString());
                    out.set(out.size() - 1, b + " " + last);
                }
            }
        }
        return out;
    }

    static Typeface loadFont(Context c, String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            String path = "fonts/" + name;
            if (name.equals("MarkaziText.ttf") || name.equals("ElMessiri.ttf") || name.equals("ReemKufi.ttf")) {
                return new Typeface.Builder(c.getAssets(), path).setFontVariationSettings("'wght' 600").build();
            }
            return Typeface.createFromAsset(c.getAssets(), path);
        } catch (Exception e) {
            return null;
        }
    }

    private static float scaleFor(String f) {
        if (f == null) return 1f;
        if (f.startsWith("Lateef")) return 1.28f;
        if (f.startsWith("Markazi")) return 1.12f;
        if (f.startsWith("Mirza")) return 1.08f;
        if (f.startsWith("ElMessiri") || f.startsWith("ReemKufi")) return 0.92f;
        return 1f;
    }

    // ------------------------------------------------------------------ setup

    private PoetScene scene;

    private void buildBackground() {
        if (rc.style == Recipe.SCENE) { scene = new PoetScene(rc.seed, W, H); scene.setDuration(tl.total); base = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); return; }
        base = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(base);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (rc.style == Recipe.PARCH) {
            c.drawColor(rc.top);
            for (int i = 0; i < 46; i++) {
                float x = rnd.nextFloat() * W, y = rnd.nextFloat() * H, r = 80 + rnd.nextFloat() * 380;
                int a = 18 + rnd.nextInt(40);
                p.setShader(new RadialGradient(x, y, r, withAlpha(rc.bottom, a), withAlpha(rc.bottom, 0), Shader.TileMode.CLAMP));
                c.drawCircle(x, y, r, p);
            }
            p.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.72f,
                    new int[]{0x00000000, 0x00000000, withAlpha(darker(rc.bottom, 0.45f), 150)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
        } else {
            p.setShader(new LinearGradient(0, 0, 0, H, rc.top, rc.bottom, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
        }
        p.setShader(null);

        switch (rc.style) {
            case Recipe.NIGHT: {
                stars = new float[170][];
                for (int i = 0; i < stars.length; i++)
                    stars[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H * 0.85f,
                            0.8f + rnd.nextFloat() * 2.6f, 0.3f + rnd.nextFloat() * 1.6f, rnd.nextFloat() * 6.28f};
                break;
            }
            case Recipe.GEO: {
                geoPath = new Path();
                float sp = 150 + rnd.nextInt(70), R = sp * 0.46f;
                float D = (float) Math.hypot(W, H) * 0.7f;
                for (float y = -D; y <= D; y += sp)
                    for (float x = -D; x <= D; x += sp) addStar(geoPath, x, y, R);
                break;
            }
            case Recipe.BOKEH: {
                blobSprite = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
                Canvas bc = new Canvas(blobSprite);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                bp.setShader(new RadialGradient(128, 128, 128, new int[]{0xFFFFFFFF, 0x88FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                bc.drawCircle(128, 128, 128, bp);
                blobs = new float[22][];
                for (int i = 0; i < blobs.length; i++)
                    blobs[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H, 60 + rnd.nextFloat() * 220,
                            6 + rnd.nextFloat() * 22, 0.05f + rnd.nextFloat() * 0.2f, rnd.nextInt(3), rnd.nextFloat() * 6.28f};
                break;
            }
            case Recipe.DUNES: {
                dunes = new double[4][];
                for (int i = 0; i < 4; i++)
                    dunes[i] = new double[]{0.66 + i * 0.075 + rnd.nextDouble() * 0.02, 25 + rnd.nextDouble() * 50,
                            0.002 + rnd.nextDouble() * 0.003, rnd.nextDouble() * 6.28, 0.004 + rnd.nextDouble() * 0.004,
                            rnd.nextDouble() * 6.28, 4 + rnd.nextDouble() * 10};
                break;
            }
            case Recipe.SILK: {
                silk = new double[3][];
                for (int i = 0; i < 3; i++)
                    silk[i] = new double[]{0.25 + rnd.nextDouble() * 0.5, 60 + rnd.nextDouble() * 140, 0.002 + rnd.nextDouble() * 0.003,
                            rnd.nextDouble() * 6.28, 0.2 + rnd.nextDouble() * 0.4, 80 + rnd.nextDouble() * 160};
                break;
            }
            default:
        }
    }

    private void buildOverlays() {
        vignette.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.78f,
                new int[]{0x00000000, 0x00000000, rc.light() ? 0x55301E0E : 0xA0000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        Bitmap noise = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        int[] px = new int[160 * 160];
        for (int i = 0; i < px.length; i++) {
            int g = rnd.nextInt(256);
            px[i] = Color.argb(255, g, g, g);
        }
        noise.setPixels(px, 0, 160, 0, 0, 160, 160);
        grain.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        grain.setAlpha(rc.light() ? 26 : 14);
        grain.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.OVERLAY));

        if (rc.particles > 0) {
            int n = rc.particles == 1 ? 60 : 40;
            motes = new float[n][];
            for (int i = 0; i < n; i++)
                motes[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H, 1.4f + rnd.nextFloat() * 3.2f,
                        (rc.particles == 1 ? 8 : 26) + rnd.nextFloat() * 20, rnd.nextFloat() * 6.28f, 0.15f + rnd.nextFloat() * 0.45f};
        }
        stroke.setStyle(Paint.Style.STROKE);
    }

    private static void addStar(Path p, float x, float y, float R) {
        for (int sq = 0; sq < 2; sq++) {
            double off = sq * Math.PI / 4;
            for (int k = 0; k < 4; k++) {
                double a = off + k * Math.PI / 2;
                float px = x + (float) (R * Math.cos(a)), py = y + (float) (R * Math.sin(a));
                if (k == 0) p.moveTo(px, py); else p.lineTo(px, py);
            }
            p.close();
        }
        p.addCircle(x, y, R * 0.32f, Path.Direction.CW);
    }

    /** One size for all verses of the video, so it looks consistent. */
    private float pickVerseSize() {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(verseTf);
        float max = 96 * fontScale, min = 54 * fontScale;
        float size = max;
        for (Poem.Verse v : poem.verses) {
            for (String s : new String[]{v.a, v.b}) {
                if (s.isEmpty()) continue;
                tp.setTextSize(max);
                float w = tp.measureText(s);
                if (w > MAX_W) size = Math.min(size, Math.max(min, max * MAX_W / w * 0.98f));
            }
        }
        return size;
    }

    // ------------------------------------------------------------------ frame

    void draw(Canvas c, double t) {
        drawBackground(c, t);
        drawMotes(c, t);
        c.drawRect(0, 0, W, H, vignette);
        grainM.setTranslate(rnd.nextInt(160), rnd.nextInt(160));
        grain.getShader().setLocalMatrix(grainM);
        c.drawRect(0, 0, W, H, grain);

        drawHeader(c, t);
        for (int si = 0; si < tl.segs.size(); si++) {
            Timeline.Seg s = tl.segs.get(si);
            if (t < s.showStart || t > s.showEnd + 0.4) continue;
            boolean quick = s.type == Timeline.STORY;    // subtitles switch fast, without overlapping
            float in = si == 0 ? 1f : Util.ease((t - s.showStart) / (quick ? 0.1 : 0.45));   // first verse is there on frame one
            float out = 1f - Util.ease((t - s.showEnd) / (quick ? 0.08 : 0.38));
            float alpha = Math.min(in, out);
            if (alpha <= 0.001f) continue;
            if (s.type == Timeline.VERSE) drawVerse(c, s, t, alpha);
            else if (s.type == Timeline.HOOK) drawHook(c, s, t, alpha);
            else if (s.type == Timeline.STORY) drawStory(c, s, t, alpha);
            else if (s.type == Timeline.QUOTE) drawQuote(c, s, t);
            else drawMeaning(c, s, t, alpha);
        }
        drawHandle(c, t);
    }

    void setPhoto(Nature.Photo p) {
        photo = p;
        overlay = p.snowy ? 2 : rnd.nextInt(3);
        float ang = rnd.nextFloat() * 6.28f;
        panX = (float) Math.cos(ang) * 60f;
        panY = (float) Math.sin(ang) * 90f;
        boolean in = rnd.nextBoolean();
        zoomFrom = in ? 1.0f : 1.1f;
        zoomTo = in ? 1.1f : 1.0f;
        mist = new float[9][];
        for (int i = 0; i < mist.length; i++)
            mist[i] = new float[]{rnd.nextFloat() * W, H * (0.35f + rnd.nextFloat() * 0.6f), 260 + rnd.nextFloat() * 380,
                    8 + rnd.nextFloat() * 18, 0.05f + rnd.nextFloat() * 0.08f};
        if (blobSprite == null) {
            blobSprite = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            Canvas bc = new Canvas(blobSprite);
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
            bp.setShader(new RadialGradient(128, 128, 128, new int[]{0xFFFFFFFF, 0x88FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            bc.drawCircle(128, 128, 128, bp);
        }
        if (motes == null) {
            motes = new float[p.snowy ? 90 : 55][];
            for (int i = 0; i < motes.length; i++)
                motes[i] = new float[]{rnd.nextFloat() * W, rnd.nextFloat() * H, 1.6f + rnd.nextFloat() * 3.4f,
                        (p.snowy ? 40 : 10) + rnd.nextFloat() * 25, rnd.nextFloat() * 6.28f, 0.25f + rnd.nextFloat() * 0.45f};
        }
        // darken for readable text: overall + stronger behind the text area
        shade.setShader(new LinearGradient(0, 0, 0, H,
                new int[]{0x59000000, 0x40000000, 0x59000000, 0x73000000}, new float[]{0f, 0.3f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        // soft vignette only, so the picture fills the screen edge to edge
        vignette.setShader(new RadialGradient(W / 2f, H * 0.46f, H * 0.85f,
                new int[]{0x00000000, 0x00000000, 0x38000000}, new float[]{0f, 0.65f, 1f}, Shader.TileMode.CLAMP));
    }

    /** Several photos (stories): each gets an equal share of the video, with a soft cross-fade between them. */
    java.util.List<Nature.Photo> gallery;

    void setGallery(java.util.List<Nature.Photo> g) {
        gallery = g;
        setPhoto(g.get(0));
    }

    private void kenBurns(Canvas c, Bitmap b, float k, int alpha, int idx) {
        boolean in = (idx % 2 == 0) == (zoomTo > zoomFrom);
        float z = in ? 1.08f + 0.1f * Util.ease(k) : 1.18f - 0.1f * Util.ease(k);
        float dir = idx % 2 == 0 ? 1f : -1f;
        float base = Math.max((float) W / b.getWidth(), (float) H / b.getHeight());
        float sc = base * z;
        // keep the drift inside the picture's extra margin, so the edges are never visible
        float mx = (b.getWidth() * sc - W) / 2f, my = (b.getHeight() * sc - H) / 2f;
        float dx = Math.max(-mx, Math.min(mx, dir * panX * (k - 0.5f)));
        float dy = Math.max(-my, Math.min(my, panY * (k - 0.5f)));
        m.reset();
        m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
        m.postScale(sc, sc);
        m.postTranslate(W / 2f + dx, H / 2f + dy);
        bmpPaint.setAlpha(alpha);
        c.drawBitmap(b, m, bmpPaint);
        bmpPaint.setAlpha(255);
    }

    private void drawPhoto(Canvas c, double t) {
        double T = Math.max(1, tl.total);
        if (gallery != null && gallery.size() > 1) {
            int n = gallery.size();
            double f = t / T * n;
            int i = Math.min(n - 1, (int) f);
            float frac = (float) (f - i);
            kenBurns(c, gallery.get(i).bitmap, frac, 255, i);
            double fadeLen = 0.8 * n / T;   // 0.8 s cross-fade
            if (i + 1 < n && frac > 1 - fadeLen) {
                float a = (float) ((frac - (1 - fadeLen)) / fadeLen);
                kenBurns(c, gallery.get(i + 1).bitmap, 0f, (int) (255 * Util.ease(a)), i + 1);
            }
        } else {
            kenBurns(c, photo.bitmap, (float) (t / T), 255, 0);
        }
        c.drawRect(0, 0, W, H, shade);
        if (overlay == 0) {          // drifting mist
            bmpPaint.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN));
            RectF r = new RectF();
            for (float[] f : mist) {
                float x = (float) (((f[0] + t * f[3]) % (W + 2 * f[2]) + (W + 2 * f[2])) % (W + 2 * f[2])) - f[2];
                bmpPaint.setAlpha((int) (255 * f[4]));
                r.set(x - f[2], f[1] - f[2] * 0.45f, x + f[2], f[1] + f[2] * 0.45f);
                c.drawBitmap(blobSprite, null, r, bmpPaint);
            }
            bmpPaint.setColorFilter(null);
            bmpPaint.setAlpha(255);
        } else if (overlay == 1) {   // soft light rays from the top
            for (int i = 0; i < 4; i++) {
                float x0 = W * (0.1f + i * 0.27f) + 60f * (float) Math.sin(t * 0.15 + i);
                float a = 0.06f + 0.04f * (float) Math.sin(t * 0.4 + i * 1.7);
                Path p = new Path();
                p.moveTo(x0 - 40, 0);
                p.lineTo(x0 + 40, 0);
                p.lineTo(x0 + 260, H * 0.9f);
                p.lineTo(x0 + 60, H * 0.9f);
                p.close();
                fill.setShader(new LinearGradient(0, 0, 0, H * 0.9f, withAlpha(0xFFFFF4D6, (int) (255 * a)), 0x00FFF4D6, Shader.TileMode.CLAMP));
                c.drawPath(p, fill);
            }
            fill.setShader(null);
        }
        if (overlay == 2 || overlay == 1) drawMotesNature(c, t);
    }

    private void drawMotesNature(Canvas c, double t) {
        boolean snow = photo != null && photo.snowy;
        for (float[] p : motes) {
            float y = snow ? (float) (((p[1] + t * p[3]) % H + H) % H) : (float) (((p[1] - t * p[3]) % H + H) % H);
            float x = p[0] + 22f * (float) Math.sin(t * 0.5 + p[4]);
            fill.setColor(withAlpha(0xFFFFFFFF, (int) (255 * p[5] * (snow ? 0.9f : 0.6f))));
            c.drawCircle(x, y, p[2], fill);
        }
    }

    private void drawBackground(Canvas c, double t) {
        if (photo != null) { drawPhoto(c, t); return; }
        if (scene != null) { scene.draw(c, t); return; }
        double T = Math.max(1, tl.total);
        switch (rc.style) {
            case Recipe.PARCH: {
                float s = 1f + 0.05f * (float) (t / T);
                m.setScale(s, s, W / 2f, H / 2f);
                c.drawBitmap(base, m, bmpPaint);
                break;
            }
            case Recipe.NIGHT: {
                c.drawBitmap(base, 0, 0, null);
                float mx = W * 0.76f - (float) t * 3f, my = H * 0.14f + (float) t * 1.2f;
                fill.setShader(new RadialGradient(mx, my, 230, withAlpha(rc.accent, 110), withAlpha(rc.accent, 0), Shader.TileMode.CLAMP));
                c.drawCircle(mx, my, 230, fill);
                fill.setShader(null);
                fill.setColor(withAlpha(rc.text, 235));
                c.drawCircle(mx, my, 44, fill);
                fill.setColor(withAlpha(rc.top, 255));
                c.drawCircle(mx + 18, my - 10, 40, fill);   // crescent
                for (float[] s : stars) {
                    float tw = 0.5f + 0.5f * (float) Math.sin(t * s[3] * 2 + s[4]);
                    fill.setColor(withAlpha(rc.text, (int) (60 + 180 * tw)));
                    c.drawCircle(s[0], s[1], s[2], fill);
                }
                break;
            }
            case Recipe.GEO: {
                c.drawBitmap(base, 0, 0, null);
                c.save();
                c.translate(W / 2f, H * 0.46f);
                c.rotate((float) (t * 1.6));
                float sc = 1f + 0.04f * (float) Math.sin(t * 0.25);
                c.scale(sc, sc);
                stroke.setStrokeWidth(2.2f);
                stroke.setColor(withAlpha(rc.accent, 46));
                c.drawPath(geoPath, stroke);
                c.restore();
                break;
            }
            case Recipe.BOKEH: {
                c.drawBitmap(base, 0, 0, null);
                RectF r = new RectF();
                for (float[] b : blobs) {
                    float rad = b[2];
                    float y = (float) (((b[1] - t * b[3]) % (H + 2 * rad) + (H + 2 * rad)) % (H + 2 * rad)) - rad;
                    float x = b[0] + 30f * (float) Math.sin(t * 0.3 + b[6]);
                    int col = b[5] == 0 ? rc.accent : b[5] == 1 ? rc.text : blend(rc.accent, rc.bottom, 0.5f);
                    float a = b[4] * (0.7f + 0.3f * (float) Math.sin(t * 0.8 + b[6]));
                    bmpPaint.setColorFilter(new PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN));
                    bmpPaint.setAlpha((int) (255 * a));
                    r.set(x - rad, y - rad, x + rad, y + rad);
                    c.drawBitmap(blobSprite, null, r, bmpPaint);
                }
                bmpPaint.setColorFilter(null);
                bmpPaint.setAlpha(255);
                break;
            }
            case Recipe.DUNES: {
                c.drawBitmap(base, 0, 0, null);
                float sx = W * 0.62f, sy = H * 0.64f - (float) t * 1.5f;
                fill.setShader(new RadialGradient(sx, sy, W * 0.42f, withAlpha(rc.accent, 170), withAlpha(rc.accent, 0), Shader.TileMode.CLAMP));
                c.drawCircle(sx, sy, W * 0.42f, fill);
                fill.setShader(null);
                fill.setColor(withAlpha(rc.accent, 235));
                c.drawCircle(sx, sy, 62, fill);
                for (int i = 0; i < dunes.length; i++) {
                    double[] d = dunes[i];
                    Path p = new Path();
                    p.moveTo(0, H);
                    for (int x = 0; x <= W; x += 24) {
                        double y = H * d[0] + d[1] * Math.sin(x * d[2] + d[3] + t * 0.02 * d[6])
                                + d[1] * 0.45 * Math.sin(x * d[4] + d[5] - t * 0.015 * d[6]);
                        p.lineTo(x, (float) y);
                    }
                    p.lineTo(W, H);
                    p.close();
                    float k = 0.72f - i * 0.16f;   // nearer dunes are darker
                    fill.setColor(darker(blend(rc.bottom, rc.top, 0.35f), k));
                    c.drawPath(p, fill);
                }
                break;
            }
            case Recipe.SILK: {
                c.drawBitmap(base, 0, 0, null);
                for (double[] s : silk) {
                    Path p = new Path();
                    float y0 = (float) (H * s[0]);
                    p.moveTo(0, y0);
                    for (int x = 0; x <= W; x += 24)
                        p.lineTo(x, (float) (y0 + s[1] * Math.sin(x * s[2] + s[3] + t * s[4])));
                    for (int x = W; x >= 0; x -= 24)
                        p.lineTo(x, (float) (y0 + s[5] + s[1] * 0.8 * Math.sin(x * s[2] * 1.3 + s[3] + 1 + t * s[4] * 0.8)));
                    p.close();
                    fill.setShader(new LinearGradient(0, y0 - (float) s[1], 0, y0 + (float) (s[5] + s[1]),
                            withAlpha(rc.accent, 70), withAlpha(rc.accent, 0), Shader.TileMode.CLAMP));
                    c.drawPath(p, fill);
                }
                fill.setShader(null);
                break;
            }
            default:
                c.drawBitmap(base, 0, 0, null);
        }
    }

    private void drawMotes(Canvas c, double t) {
        if (motes == null || photo != null) return;
        int col = rc.particles == 2 ? rc.accent : rc.text;
        for (float[] p : motes) {
            float y = (float) (((p[1] - t * p[3]) % H + H) % H);
            float x = p[0] + 18f * (float) Math.sin(t * 0.5 + p[4]);
            float fl = rc.particles == 2 ? (0.6f + 0.4f * (float) Math.sin(t * 5 + p[4])) : 1f;
            fill.setColor(withAlpha(col, (int) (255 * p[5] * fl)));
            c.drawCircle(x, y, p[2], fill);
        }
    }

    // ------------------------------------------------------------------ text

    private StaticLayout layout(String text, Typeface tf, float size, int color, float width, float spacing) {
        String k = text + "|" + size + "|" + color + "|" + width + "|" + (tf == verseTf);
        StaticLayout l = cache.get(k);
        if (l != null) return l;
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setTypeface(tf);
        tp.setTextSize(size);
        tp.setColor(color);
        if (rc.light()) tp.setShadowLayer(2f, 0, 1f, 0x33000000);
        else tp.setShadowLayer(10f, 0, 3f, 0xAA000000);
        l = StaticLayout.Builder.obtain(text, 0, text.length(), tp, (int) width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .setLineSpacing(0, spacing)
                .setIncludePad(true)
                .build();
        cache.put(k, l);
        return l;
    }

    /**
     * Draws a layout centred at (CX, top), revealed right-to-left by `reveal` (0..1), faded by `alpha`.
     */
    private void drawText(Canvas c, StaticLayout l, float top, float alpha, float reveal, int anim) {
        if (reveal <= 0 || alpha <= 0) return;
        float x = CX - l.getWidth() / 2f;
        float minL = Float.MAX_VALUE, maxR = 0;
        for (int i = 0; i < l.getLineCount(); i++) {
            minL = Math.min(minL, l.getLineLeft(i));
            maxR = Math.max(maxR, l.getLineRight(i));
        }
        if (minL > maxR) { minL = 0; maxR = l.getWidth(); }
        float h = l.getHeight();
        float l0 = x + minL - 30, r0 = x + maxR + 30, t0 = top - 30, b0 = top + h + 30;

        float a = alpha, dy = 0, sc = 1f;
        if (anim == Recipe.A_FADE) { a *= Util.ease(reveal * 1.6); dy = (1 - Util.ease(reveal * 1.6)) * 34; }
        else if (anim == Recipe.A_SCALE) { a *= Util.ease(reveal * 1.8); sc = 0.93f + 0.07f * Util.ease(reveal * 1.8); }

        layerPaint.setAlpha((int) (255 * Util.clamp(a)));
        int save = c.saveLayer(l0, t0 + dy, r0, b0 + dy, layerPaint);
        c.translate(0, dy);
        if (sc != 1f) c.scale(sc, sc, CX, top + h / 2f);
        c.save();
        c.translate(x, top);
        l.draw(c);
        c.restore();
        if (anim == Recipe.A_WIPE && reveal < 1f) {
            float edge = 110;
            float span = (maxR - minL) + edge;
            float xr = x + maxR - reveal * span;   // visible where X > xr + edge (soft edge between)
            maskPaint.setShader(new LinearGradient(xr, 0, xr + edge, 0, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP));
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            c.drawRect(l0, t0, r0, b0, maskPaint);
            maskPaint.setXfermode(null);
            maskPaint.setShader(null);
        }
        c.restoreToCount(save);
    }

    private void drawVerse(Canvas c, Timeline.Seg s, double t, float alpha) {
        Poem.Verse v = poem.verses.get(s.index);
        StaticLayout la = layout(v.a, verseTf, verseSize, rc.text, MAX_W, quran ? 1.3f : 1.22f);
        StaticLayout lb = v.b.isEmpty() ? null : layout(v.b, verseTf, verseSize, rc.text, MAX_W, 1.22f);
        float gap = verseSize * 0.55f;
        float blockH = la.getHeight() + (lb == null ? 0 : gap + lb.getHeight());
        // Quran translations under the ayah
        java.util.List<StaticLayout> trs = new java.util.ArrayList<>();
        if (quran && !v.tr.isEmpty()) {
            for (String tx : v.tr) if (!tx.isEmpty()) trs.add(layout(tx, Typeface.DEFAULT, 36, withAlpha(rc.text, 225), MAX_W, 1.3f));
            for (StaticLayout l : trs) blockH += 26 + l.getHeight();
        }
        float top = wide ? Math.max(H * 0.30f, H * 0.58f - blockH / 2f)
                : Math.max(H * 0.27f, (quran && !trs.isEmpty() ? H * 0.46f : H * rc.textY) - blockH / 2f);

        double aEnd = lb == null ? s.end : s.split;
        float ra = (float) ((t - s.start + 0.15) / Math.max(0.3, (aEnd - s.start) * 0.88));
        if (t > s.end) ra = 1f;
        // Quran: the ayah text appears quickly (0.4 s), not slowly across the whole recitation
        if (quran) ra = s.showStart <= 0.01 ? 1f : (float) ((t - s.showStart) / 0.4);
        drawText(c, la, top, alpha, Util.clamp(ra), quran && rc.anim == Recipe.A_WIPE ? Recipe.A_FADE : rc.anim);
        if (lb != null) {
            float yMid = top + la.getHeight() + gap / 2f;
            float rb = (float) ((t - s.split + 0.1) / Math.max(0.3, (s.end - s.split) * 0.88));
            if (t > s.end) rb = 1f;
            diamond(c, CX, yMid, 9, withAlpha(rc.accent, (int) (220 * alpha * Util.clamp(ra * 2))));
            drawText(c, lb, top + la.getHeight() + gap, alpha, Util.clamp(rb), rc.anim);
        }
        if (!trs.isEmpty()) {
            float y = top + la.getHeight() + 26;
            for (int i = 0; i < trs.size(); i++) {
                if (i > 0) {   // thin divider between two translations
                    stroke.setStrokeWidth(1.5f);
                    stroke.setColor(withAlpha(rc.accent, (int) (120 * alpha)));
                    c.drawLine(CX - 60, y - 13, CX + 60, y - 13, stroke);
                }
                drawText(c, trs.get(i), y, alpha * 0.95f, Util.clamp(ra * 1.3f), Recipe.A_FADE);
                y += trs.get(i).getHeight() + 26;
            }
        }
    }

    // ---------------- Stories: big subtitles on a soft dark box, in English or Arabic
    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void drawStory(Canvas c, Timeline.Seg s, double t, float alpha) {
        if (s.index >= poem.spoken.size()) return;
        StaticLayout l = layout(poem.spoken.get(s.index), verseTf, 60, 0xFFFFFFFF, MAX_W, 1.25f);
        float top = H * 0.56f - l.getHeight() / 2f;
        float minL = Float.MAX_VALUE, maxR = 0;
        for (int i = 0; i < l.getLineCount(); i++) { minL = Math.min(minL, l.getLineLeft(i)); maxR = Math.max(maxR, l.getLineRight(i)); }
        float x = CX - l.getWidth() / 2f;
        float in = Util.ease((t - s.showStart) / 0.25);
        boxPaint.setColor(0x000000);
        boxPaint.setAlpha((int) (150 * alpha * in));
        c.drawRoundRect(x + minL - 34, top - 22, x + maxR + 34, top + l.getHeight() + 22, 26, 26, boxPaint);
        drawText(c, l, top, alpha, Util.clamp((t - s.showStart) / 0.25), Recipe.A_SCALE);
    }

    private void drawHook(Canvas c, Timeline.Seg s, double t, float alpha) {
        StaticLayout l = layout(poem.hook, bodyTf, 58, rc.text, MAX_W, 1.3f);
        float top = H * rc.textY - l.getHeight() / 2f;
        float rv = (float) ((t - s.showStart) / 0.6);
        drawText(c, l, top, alpha, Util.clamp(rv), Recipe.A_FADE);
    }

    private void drawMeaning(Canvas c, Timeline.Seg s, double t, float alpha) {
        StaticLayout label = layout("المعنى", bodyTf, 44, rc.accent, MAX_W, 1.1f);
        StaticLayout l = layout(poem.meaning, bodyTf, 50, rc.text, MAX_W, 1.35f);
        float blockH = label.getHeight() + 24 + l.getHeight();
        float top = H * rc.textY - blockH / 2f;
        float rv = (float) ((t - s.showStart) / 0.6);
        drawText(c, label, top, alpha, Util.clamp(rv), Recipe.A_FADE);
        drawText(c, l, top + label.getHeight() + 24, alpha, Util.clamp(rv - 0.15), Recipe.A_FADE);
    }

    // ---------------- Arabic quote: the words, then who said them, over the photo

    private final Paint quoteShade = new Paint();

    private void drawQuote(Canvas c, Timeline.Seg s, double t) {
        String q = poem.qText;
        int words = q.split("\\s+").length;
        float size = (words <= 10 ? 70 : words <= 18 ? 60 : words <= 26 ? 52 : 46) * fontScale;
        float width = wide ? W * 0.6f : MAX_W;
        StaticLayout lq = layout(q, verseTf, size, rc.text, width, 1.45f);
        StaticLayout ln = layout("— " + poem.qPerson, bodyTf, 44 * fontScale, rc.accent, width, 1.1f);
        StaticLayout li = poem.qInfo.isEmpty() ? null : layout(poem.qInfo, bodyTf, 30 * fontScale, (rc.text & 0x00FFFFFF) | 0xCC000000, width, 1.1f);
        float mark = 110 * fontScale;
        float block = mark + lq.getHeight() + 46 + ln.getHeight() + (li == null ? 0 : 14 + li.getHeight());
        float top = H * (wide ? 0.5f : 0.46f) - block / 2f;
        float fadeOut = 1f - Util.ease((t - (tl.total - 0.9)) / 0.8);
        // a soft dark band so the words read on any photo
        float a0 = Util.ease(t / 0.8) * fadeOut;
        quoteShade.setShader(new android.graphics.LinearGradient(0, top - 160, 0, top + block + 160,
                new int[]{0x00000000, 0x8C000000, 0x8C000000, 0x00000000}, new float[]{0f, 0.25f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        quoteShade.setAlpha((int) (255 * a0));
        c.drawRect(0, top - 160, W, top + block + 160, quoteShade);
        // the quote mark, the quote (rises in), then the name a moment later
        StaticLayout qm = layout("❝", verseTf, mark * 0.9f, rc.accent, width, 1f);
        drawText(c, qm, top, 0.8f * fadeOut, (float) Math.min(1, t / 0.6), Recipe.A_FADE);
        drawText(c, lq, top + mark, fadeOut, (float) Math.min(1, (t - 0.2) / 1.1), rc.anim == Recipe.A_SCALE ? Recipe.A_SCALE : Recipe.A_FADE);
        float y = top + mark + lq.getHeight() + 46;
        drawText(c, ln, y, fadeOut, (float) Math.min(1, (t - 1.4) / 0.8), Recipe.A_FADE);
        if (li != null) drawText(c, li, y + ln.getHeight() + 14, fadeOut, (float) Math.min(1, (t - 1.8) / 0.8), Recipe.A_FADE);
    }

    private void drawHeader(Canvas c, double t) {
        if (poem.poet.isEmpty() || poem.quote) return;
        float a = 1f;
        StaticLayout name = layout(poem.poet, verseTf, 50 * fontScale, rc.accent, MAX_W, 1.1f);
        float top = wide ? H * 0.07f : H * 0.155f;
        drawText(c, name, top, a, 1f, Recipe.A_FADE);
        float y = top + name.getHeight() + 8;
        if (!poem.era.isEmpty()) {
            StaticLayout era = layout(poem.era, bodyTf, 32, withAlpha(rc.text, 180), MAX_W, 1.1f);
            drawText(c, era, y, a, 1f, Recipe.A_FADE);
            y += era.getHeight() + 6;
        }
        int col = withAlpha(rc.accent, (int) (200 * a));
        stroke.setStrokeWidth(2f);
        stroke.setColor(col);
        c.drawLine(CX - 150, y + 14, CX - 24, y + 14, stroke);
        c.drawLine(CX + 24, y + 14, CX + 150, y + 14, stroke);
        diamond(c, CX, y + 14, 8, col);
    }

    private void drawHandle(Canvas c, double t) {
        if (handle.isEmpty()) return;
        if (quran && !poem.translations.isEmpty() && !wide) return;   // the space is used by the translations
        float a = Util.ease((t - 0.3) / 0.8) * 0.6f;
        StaticLayout l = layout(handle, bodyTf, 34, rc.text, MAX_W, 1.0f);
        drawText(c, l, wide ? H * 0.91f : H * 0.715f, a, 1f, Recipe.A_FADE);
    }

    private void diamond(Canvas c, float x, float y, float r, int color) {
        Path p = new Path();
        p.moveTo(x, y - r);
        p.lineTo(x + r, y);
        p.lineTo(x, y + r);
        p.lineTo(x - r, y);
        p.close();
        fill.setShader(null);
        fill.setColor(color);
        c.drawPath(p, fill);
    }

    // ------------------------------------------------------------------ colour helpers

    static int withAlpha(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    static int darker(int c, float k) {
        return Color.rgb((int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }

    static int blend(int a, int b, float k) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * k),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * k),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k));
    }
}
