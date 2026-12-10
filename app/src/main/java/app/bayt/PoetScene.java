package app.bayt;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A drawn desert night for poetry: a poet reciting, his horse, mountains, palms and a campfire under the moon.
 * Everything is drawn in code from the seed, so the same seed always gives the very same scene (that's how a
 * scene the user likes is kept). Heavy parts are drawn once into 3 layers; each frame only adds the light that moves.
 */
final class PoetScene {
    // silhouettes, drawn by hand (SVG-style path data; horse box 200x200 facing left, poet box 120x260 facing right)
    private static final String HORSE = "M60 95 C56 82 50 68 43 58 L24 64 C16 66 11 61 13 55 C18 44 29 32 39 25 L41 13 L46 22 L51 14 L53 26 "
        + "C60 30 66 36 72 44 C78 50 84 56 92 62 C110 66 130 64 148 66 C162 66 170 74 172 84 C182 86 190 100 188 130 C186 145 180 150 176 152 "
        + "C178 135 176 110 170 98 C172 110 166 122 160 128 L163 150 C165 165 168 182 166 196 L172 200 L158 200 L158 194 "
        + "C156 178 150 160 148 146 C135 134 110 134 92 132 L91 160 C91 175 93 188 93 196 L99 200 L85 200 L85 194 "
        + "C83 180 81 160 79 142 L74 168 L72 196 L78 200 L65 200 L65 194 C66 175 68 150 66 130 C62 118 58 106 60 95 Z";
    private static final String MANE = "M41 24 C52 26 62 34 70 42 C78 50 86 56 93 61 L88 64 C80 60 72 54 64 47 C58 41 50 33 42 30 Z";
    private static final String POET = "M56 12 C66 12 72 20 71 30 C71 36 69 40 66 43 C68 46 70 50 72 52 C80 56 86 60 88 66 L98 62 L110 42 "
        + "C113 36 121 35 122 41 C122 45 119 49 117 51 L106 74 C100 82 94 82 91 86 C93 130 97 200 107 258 L109 260 "
        + "L14 260 C20 220 26 160 31 110 C27 96 29 80 35 66 C37 58 39 50 41 44 C39 34 42 20 56 12 Z";
    private static final String TENT = "M0 100 L18 40 L60 18 L100 34 L140 14 L182 40 L200 100 L150 100 L140 62 L128 100 Z";

    // {sky top, sky mid, sky low, horizon, far mountains, near mountains, dunes, silhouettes, moon}
    private static final int[][] PAL = {
        {0xFF060A1C, 0xFF18224A, 0xFF6B4560, 0xFFD48A5C, 0xFF4A3858, 0xFF2C2040, 0xFF1A1224, 0xFF0A070D, 0xFFFBF1D6},
        {0xFF050A16, 0xFF0D1F3A, 0xFF1F3F5C, 0xFF5D7F8F, 0xFF2A4058, 0xFF172A3E, 0xFF0E1A28, 0xFF05080D, 0xFFEFF4F6},
        {0xFF140C28, 0xFF3E2648, 0xFFB0604A, 0xFFF0B070, 0xFF7A4A50, 0xFF4A2A38, 0xFF2A1622, 0xFF120A10, 0xFFFFE8B0},
        {0xFF04060C, 0xFF101828, 0xFF2A3550, 0xFF6A7090, 0xFF3A4260, 0xFF222A40, 0xFF141A2A, 0xFF06080E, 0xFFF2F2FA},
        {0xFF120818, 0xFF3A1030, 0xFFA0303A, 0xFFF07A3A, 0xFF5A2030, 0xFF34121E, 0xFF1E0A12, 0xFF0C0408, 0xFFFFE0C0}};

    private final int W, H;
    private final int[] pal;
    private final Bitmap sky, hills, front;
    private final float[][] stars;
    private final float[][] sand;
    private final float moonX, moonY, moonR, fireX, groundY, scale;
    private final boolean fire, sunrise;
    private final double shootAt;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix m = new Matrix();

    PoetScene(long seed, int W, int H) {
        this.W = W;
        this.H = H;
        Random r = new Random(seed);
        pal = PAL[r.nextInt(PAL.length)];
        sunrise = pal == PAL[2] || pal == PAL[4];
        scale = Math.min(W, H) / 1080f * (W > H ? 0.8f : 1f);
        boolean flip = r.nextBoolean();
        groundY = H * (W > H ? 0.86f : 0.84f);
        moonR = 62 * scale;
        moonX = flip ? W * 0.26f : W * 0.74f;
        moonY = sunrise ? H * 0.60f : H * (0.12f + r.nextFloat() * 0.07f);
        fire = r.nextFloat() < 0.75f;
        shootAt = 3 + r.nextDouble() * 20;

        // ---- sky (gradient only; stars and moon move/twinkle, drawn each frame)
        sky = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(sky);
        p.setShader(new LinearGradient(0, 0, 0, groundY, new int[]{pal[0], pal[1], pal[2], pal[3]},
                new float[]{0f, 0.55f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
        stars = new float[sunrise ? 70 : 170][];
        for (int i = 0; i < stars.length; i++)
            stars[i] = new float[]{r.nextFloat() * W, r.nextFloat() * H * (sunrise ? 0.35f : 0.55f),
                    (0.8f + r.nextFloat() * 1.9f) * scale, 0.3f + r.nextFloat() * 1.6f, r.nextFloat() * 6.28f, 0.3f + r.nextFloat() * 0.7f};

        // ---- mountains and back dunes (transparent layer)
        hills = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        c = new Canvas(hills);
        p.setColor(pal[4]);
        c.drawPath(mountains(r, H * 0.62f, 300 * scale, 4), p);
        p.setColor(pal[5]);
        c.drawPath(mountains(r, H * 0.69f, 200 * scale, 5), p);
        p.setColor(pal[6]);
        c.drawPath(dune(H * 0.765f, 30 * scale, r.nextFloat() * 6f), p);

        // ---- foreground: ground, palms, tent, horse(s), the poet — one colour, a silhouette
        front = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        c = new Canvas(front);
        p.setColor(pal[7]);
        c.drawPath(dune(groundY, 12 * scale, 1.2f), p);
        c.save();
        if (flip) c.scale(-1, 1, W / 2f, 0);
        float u = W > H ? W * 0.62f : W;          // landscape: keep the group near the centre
        float x0 = W > H ? (W - u) / 2f : 0;
        int palms = r.nextInt(4);
        for (int i = 0; i < palms; i++)
            palm(c, x0 + u * (0.76f + 0.08f * i + r.nextFloat() * 0.04f), groundY + 14 * scale, (260 + r.nextFloat() * 200) * scale,
                    (r.nextFloat() - 0.6f) * 90 * scale, r);
        if (palms < 2 && r.nextFloat() < 0.4f) shape(c, TENT, x0 + u * 0.80f, groundY - 100 * 1.1f * scale + 8 * scale, 1.1f * scale, false);
        else if (r.nextFloat() < 0.3f) {   // a second horse further back, smaller
            float s2 = 1.15f * scale;
            shape(c, HORSE, x0 + u * 0.74f, groundY - 200 * s2 + 4 * scale, s2, false);
            shape(c, MANE, x0 + u * 0.74f, groundY - 200 * s2 + 4 * scale, s2, false);
        }
        float hs = 1.75f * scale;
        shape(c, HORSE, x0 + u * 0.50f, groundY - 200 * hs + 10 * scale, hs, false);
        shape(c, MANE, x0 + u * 0.50f, groundY - 200 * hs + 10 * scale, hs, false);
        float ps = 1.5f * scale;
        shape(c, POET, x0 + u * 0.12f, groundY - 260 * ps + 10 * scale, ps, false);
        c.restore();
        float fx = x0 + u * 0.40f;
        fireX = flip ? W - fx : fx;

        sand = new float[36][];
        for (int i = 0; i < sand.length; i++)
            sand[i] = new float[]{r.nextFloat() * W, groundY - r.nextFloat() * 160 * scale, 8 + r.nextFloat() * 22, r.nextFloat() * 6.28f};
    }

    private double total = 60;

    /** The video's length, so the slow camera drift is spread over it and never runs past the layers' edges. */
    void setDuration(double seconds) { total = Math.max(5, seconds); }

    /** One frame of the scene at time t (seconds). */
    void draw(Canvas c, double t) {
        float prog = (float) Math.min(1, Math.max(0, t / total));
        float drift = prog * 24f;   // 0 → 24 "units" across the whole video
        // sky + stars + moon (or a low sun at dawn/sunset)
        c.drawBitmap(sky, 0, 0, null);
        for (float[] s : stars) {
            float tw = 0.5f + 0.5f * (float) Math.sin(t * s[3] * 2 + s[4]);
            p.setColor(withAlpha(0xFFFFFFFF, (int) (255 * s[5] * (0.35f + 0.65f * tw))));
            c.drawCircle(s[0] - drift * 1.2f * scale, s[1], s[2], p);
        }
        double st = t - shootAt;   // one shooting star
        if (st > 0 && st < 0.9) {
            float k = (float) (st / 0.9);
            float sx = W * 0.2f + k * W * 0.45f, sy = H * 0.08f + k * H * 0.12f;
            p.setStrokeWidth(3 * scale);
            p.setStyle(Paint.Style.STROKE);
            p.setShader(new LinearGradient(sx, sy, sx - 160 * scale, sy - 45 * scale, withAlpha(0xFFFFFFFF, (int) (230 * (1 - k))), 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawLine(sx, sy, sx - 160 * scale, sy - 45 * scale, p);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
        }
        float mx = moonX - drift * 2f * scale, my = moonY + (sunrise ? -drift * 1.4f * scale : drift * 0.8f * scale);
        float glowR = (sunrise ? 420 : 240) * scale;
        p.setShader(new RadialGradient(mx, my, glowR, withAlpha(pal[8], sunrise ? 150 : 95), withAlpha(pal[8], 0), Shader.TileMode.CLAMP));
        c.drawCircle(mx, my, glowR, p);
        p.setShader(null);
        if (sunrise) {
            p.setColor(withAlpha(pal[8], 235));
            c.drawCircle(mx, my, moonR * 1.6f, p);
        } else {
            Path moon = new Path();
            moon.addCircle(mx, my, moonR, Path.Direction.CW);
            Path bite = new Path();
            bite.addCircle(mx + moonR * 0.42f, my - moonR * 0.22f, moonR * 0.9f, Path.Direction.CW);
            moon.op(bite, Path.Op.DIFFERENCE);
            p.setColor(pal[8]);
            c.drawPath(moon, p);
        }
        // mountains move a little less than the foreground (depth)
        // layers are a little bigger than the frame and move less than their margin: no edge can ever show
        m.setScale(1.06f, 1.06f, W / 2f, H);
        m.postTranslate((12f - drift) * scale, 0);
        c.drawBitmap(hills, m, bmp);
        // campfire light on the sand, behind the figures
        if (fire) {
            float fl = 0.85f + 0.15f * (float) (Math.sin(t * 9.1) * 0.5 + Math.sin(t * 13.7 + 1) * 0.3 + Math.sin(t * 5.3) * 0.2);
            float gr = 150 * scale * fl;
            float fx = W / 2f + (fireX - W / 2f) * 1.04f + (6f - drift * 0.5f) * scale;
            float fy = H + (groundY - 6 * scale - H) * 1.04f;
            p.setShader(new RadialGradient(fx, fy, gr, 0xCCFFB04A, 0x00FF7A1A, Shader.TileMode.CLAMP));
            c.drawCircle(fx, fy, gr, p);
            p.setShader(null);
        }
        m.setScale(1.04f, 1.04f, W / 2f, H);
        m.postTranslate((6f - drift * 0.5f) * scale, 0);
        c.drawBitmap(front, m, bmp);
        if (fire) {
            for (int k = 0; k < 3; k++) {
                float hgt = (46 + 22 * (float) Math.sin(t * (7 + k * 2.3) + k * 2)) * scale * (k == 1 ? 1.25f : 0.8f);
                float w = (14 - k * 2) * scale, x = W / 2f + (fireX - W / 2f) * 1.04f + (6f - drift * 0.5f) * scale + (k - 1) * 10 * scale,
                        y = H + (groundY + 2 * scale - H) * 1.04f;
                Path f = new Path();
                f.moveTo(x - w, y);
                f.quadTo(x - w * 0.6f, y - hgt * 0.6f, x + (float) Math.sin(t * 6 + k) * 4 * scale, y - hgt);
                f.quadTo(x + w * 0.7f, y - hgt * 0.55f, x + w, y);
                f.close();
                p.setColor(k == 1 ? 0xFFFFD27A : 0xFFFF9A3C);
                c.drawPath(f, p);
            }
        }
        // a little sand in the wind
        for (float[] s : sand) {
            float x = (float) ((s[0] + t * s[2] * scale) % W), y = s[1] + (float) Math.sin(t * 1.3 + s[3]) * 6 * scale;
            p.setColor(withAlpha(pal[3], 70));
            c.drawCircle(x, y, 1.6f * scale, p);
        }
    }

    // ------------------------------------------------------------------ building blocks

    private Path mountains(Random r, float y0, float maxH, int peaks) {
        int n = 160;
        float[] y = new float[n + 1];
        float[][] pk = new float[peaks][];
        for (int i = 0; i < peaks; i++)
            pk[i] = new float[]{r.nextFloat() * W, maxH * (0.45f + 0.55f * r.nextFloat()), W * (0.16f + r.nextFloat() * 0.2f)};
        float[] noise = new float[n + 1];
        float amp = maxH * 0.06f;
        for (int i = 0; i <= n; i++) noise[i] = (r.nextFloat() - 0.5f) * amp;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 1; i < n; i++) noise[i] = (noise[i - 1] + noise[i] + noise[i + 1]) / 3f;
        for (int i = 0; i <= n; i++) {
            float x = W * i / (float) n, h = maxH * 0.08f;
            for (float[] q : pk) {
                float d = Math.abs(x - q[0]) / q[2];
                if (d < 1) h = Math.max(h, q[1] * (float) Math.pow(1 - d, 1.25));
            }
            y[i] = y0 - h + noise[i] * (0.4f + h / maxH);
        }
        Path path = new Path();
        path.moveTo(0, H);
        for (int i = 0; i <= n; i++) path.lineTo(W * i / (float) n, y[i]);
        path.lineTo(W, H);
        path.close();
        return path;
    }

    private Path dune(float y0, float amp, float ph) {
        Path path = new Path();
        path.moveTo(0, H);
        for (int i = 0; i <= 60; i++) {
            float x = W * i / 60f;
            path.lineTo(x, y0 + amp * (float) Math.sin(x / W * Math.PI * 1.3 + ph) + amp * 0.4f * (float) Math.sin(x / W * Math.PI * 3.1 + ph * 2));
        }
        path.lineTo(W, H);
        path.close();
        return path;
    }

    private void palm(Canvas c, float x, float y, float h, float lean, Random r) {
        Path trunk = new Path();
        int n = 20;
        float[] lx = new float[n + 1], rx = new float[n + 1], py = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n, cx = x + lean * t * t, w = (14 * (1 - t) + 6) * scale;
            lx[i] = cx - w / 2;
            rx[i] = cx + w / 2;
            py[i] = y - h * t;
        }
        trunk.moveTo(lx[0], py[0]);
        for (int i = 1; i <= n; i++) trunk.lineTo(lx[i], py[i]);
        for (int i = n; i >= 0; i--) trunk.lineTo(rx[i], py[i]);
        trunk.close();
        c.drawPath(trunk, p);
        float tx = x + lean, ty = y - h;
        for (int k = 0; k < 9; k++) {
            double ang = -Math.PI / 2 + (k - 4) * 0.42 + (r.nextFloat() - 0.5) * 0.2;
            float ln = h * 0.42f * (0.8f + r.nextFloat() * 0.3f), droop = ln * 0.55f;
            float ex = tx + (float) Math.cos(ang) * ln * 1.2f, ey = ty + (float) Math.sin(ang) * ln * 0.5f + droop;
            float cx = tx + (float) Math.cos(ang) * ln * 0.6f, cy = ty + (float) Math.sin(ang) * ln * 0.7f - 10 * scale;
            float nx = -(ey - ty), ny = ex - tx, nl = (float) Math.hypot(nx, ny);
            nx = nx / nl * 14 * scale;
            ny = ny / nl * 14 * scale;
            Path f = new Path();
            f.moveTo(tx, ty);
            f.quadTo(cx + nx, cy + ny, ex, ey);
            f.quadTo(cx - nx, cy - ny, tx, ty);
            f.close();
            c.drawPath(f, p);
        }
    }

    /** Draws an SVG-style path (absolute M L C Q Z) at x,y with scale s; mirror = facing the other way. */
    private void shape(Canvas c, String d, float x, float y, float s, boolean mirror) {
        Path path = parse(d);
        Matrix mm = new Matrix();
        if (mirror) { mm.setScale(-s, s); mm.postTranslate(x + 200 * s, y); }
        else { mm.setScale(s, s); mm.postTranslate(x, y); }
        path.transform(mm);
        c.drawPath(path, p);
    }

    private static final Pattern TOK = Pattern.compile("[MLCQZ]|-?\\d+(?:\\.\\d+)?");

    static Path parse(String d) {
        Path path = new Path();
        Matcher mt = TOK.matcher(d);
        java.util.List<String> t = new java.util.ArrayList<>();
        while (mt.find()) t.add(mt.group());
        char cmd = 'M';
        int i = 0;
        while (i < t.size()) {
            String s = t.get(i);
            if (Character.isLetter(s.charAt(0))) {
                cmd = s.charAt(0);
                i++;
                if (cmd == 'Z') { path.close(); continue; }
            }
            switch (cmd) {
                case 'M': path.moveTo(f(t, i), f(t, i + 1)); i += 2; cmd = 'L'; break;
                case 'L': path.lineTo(f(t, i), f(t, i + 1)); i += 2; break;
                case 'Q': path.quadTo(f(t, i), f(t, i + 1), f(t, i + 2), f(t, i + 3)); i += 4; break;
                case 'C': path.cubicTo(f(t, i), f(t, i + 1), f(t, i + 2), f(t, i + 3), f(t, i + 4), f(t, i + 5)); i += 6; break;
                default: i++;
            }
        }
        return path;
    }

    private static float f(java.util.List<String> t, int i) { return Float.parseFloat(t.get(i)); }

    private static int withAlpha(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    void recycle() {
        sky.recycle();
        hills.recycle();
        front.recycle();
    }
}
