package app.bayt;

import android.content.Context;
import android.graphics.Color;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** The look of one video. Random every time, and never the same as any of the last 400 looks. */
final class Recipe {
    static final int NIGHT = 0, PARCH = 1, GEO = 2, BOKEH = 3, DUNES = 4, SILK = 5, NSTYLES = 6;
    static final int NATURE = 6;   // real photo (Quran only), not in the random pool
    static final int SCENE = 7;    // drawn poet scene (poetry), see PoetScene

    /** Poetry: the drawn desert scene (poet, horse, mountains) unless the classic styles are chosen; a kept scene is reused. */
    void poetryLook(Context c) {
        if (Prefs.s(c, Prefs.P_BG, "scene").equals("mix")) return;
        style = SCENE;
        particles = 0;
        String lock = Prefs.s(c, Prefs.P_BG_LOCK, "");
        if (!lock.isEmpty()) try { seed = Long.parseLong(lock); } catch (Exception ignored) { }
        text = 0xFFF8F1E2;
        accent = 0xFFE9C47E;
        textY = 0.40f;
    }
    static final int A_WIPE = 0, A_FADE = 1, A_SCALE = 2, NANIM = 3;

    // {top, bottom, accent, text}
    static final int[][][] PAL = {
        { // NIGHT
            {0xFF0A0F24, 0xFF1C2550, 0xFFE6C27A, 0xFFF3EDE0}, {0xFF060A12, 0xFF16263A, 0xFF9FD3E0, 0xFFEAF2F4},
            {0xFF0D0716, 0xFF2A1640, 0xFFE4B4D8, 0xFFF5ECF4}, {0xFF050505, 0xFF1E1A14, 0xFFD9B26A, 0xFFF0E8D8},
            {0xFF071A16, 0xFF0F3A33, 0xFFE0C98A, 0xFFEFF5EE}},
        { // PARCH: base, blotch, accent, ink
            {0xFFEFE2C6, 0xFFC9A877, 0xFF8A2E1E, 0xFF2A1C12}, {0xFFF2E9D8, 0xFFB89B72, 0xFF1F4E5A, 0xFF1E1A16},
            {0xFFE9D8B4, 0xFFA67C4E, 0xFF5A2A6E, 0xFF251A10}, {0xFFF4EBDD, 0xFFC2A98A, 0xFF2E5B34, 0xFF1C1A14},
            {0xFFE6D3AE, 0xFF9E7448, 0xFF7A1F2B, 0xFF22150C}},
        { // GEO
            {0xFF0E1A1A, 0xFF06302E, 0xFFD6B25E, 0xFFF2EBDD}, {0xFF14100C, 0xFF3A2414, 0xFFE0B36A, 0xFFF6EEE2},
            {0xFF0C1022, 0xFF14284A, 0xFF7FB2D9, 0xFFEDF2F8}, {0xFF1A0C10, 0xFF45162A, 0xFFE7B97A, 0xFFF7ECE6},
            {0xFF101010, 0xFF262626, 0xFFC9A45C, 0xFFEFEAE0}},
        { // BOKEH
            {0xFF120B07, 0xFF2D170C, 0xFFF0B060, 0xFFFBF1E4}, {0xFF070B14, 0xFF13203A, 0xFF8EC5FF, 0xFFEEF4FB},
            {0xFF100714, 0xFF2C1235, 0xFFF59AC0, 0xFFFBEFF5}, {0xFF06110C, 0xFF123326, 0xFFB8E0A0, 0xFFEFF7EC},
            {0xFF0F0F0F, 0xFF2B2420, 0xFFE8D2A0, 0xFFF6F1E8}},
        { // DUNES: sky top, horizon, sun, text
            {0xFF1B1035, 0xFFE38B5A, 0xFFFFD39A, 0xFFFFF6EA}, {0xFF0D1B33, 0xFFB86B6B, 0xFFFFC2A0, 0xFFFDF3EA},
            {0xFF2B1A12, 0xFFD9A066, 0xFFFFE2A8, 0xFFFFF8EC}, {0xFF0A0A1E, 0xFF5A3A6E, 0xFFF0C0FF, 0xFFF8F0FC},
            {0xFF14202B, 0xFFCF9F6A, 0xFFFFE6B0, 0xFFFFF9EE}},
        { // SILK
            {0xFF07070A, 0xFF15121C, 0xFFC8A2FF, 0xFFF3EFFA}, {0xFF060B0A, 0xFF0E211C, 0xFF7FE0C2, 0xFFEDF8F4},
            {0xFF0B0705, 0xFF241510, 0xFFFFB27A, 0xFFFBF2EA}, {0xFF05070C, 0xFF0E1628, 0xFF8AB4FF, 0xFFEEF3FF},
            {0xFF0A0606, 0xFF2A0E12, 0xFFFF8F8F, 0xFFFCEFEF}}
    };

    int style, pal, anim, particles;
    String font;
    float textY, hue;
    long seed;
    int top, bottom, accent, text;

    boolean light() { return style == PARCH; }

    String sig() { return style + "-" + pal + "-" + anim + "-" + particles + "-" + font; }

    static Recipe random(Context c, String[] fonts) {
        Random r = new Random();
        List<String> recent = new ArrayList<>(Arrays.asList(Prefs.s(c, Prefs.RECIPES, "").split(";")));
        String lastStyle = recent.isEmpty() ? "" : recent.get(recent.size() - 1).split("-")[0];
        Recipe x = null;
        for (int tries = 0; tries < 60; tries++) {
            x = new Recipe();
            x.style = r.nextInt(NSTYLES);
            x.pal = r.nextInt(PAL[x.style].length);
            x.anim = r.nextInt(NANIM);
            x.particles = x.style == PARCH ? 0 : r.nextInt(3);
            x.font = fonts.length == 0 ? "" : fonts[r.nextInt(fonts.length)];
            if (String.valueOf(x.style).equals(lastStyle) && tries < 30) continue;   // vary back-to-back videos
            if (!recent.contains(x.sig())) break;
        }
        x.seed = r.nextLong();
        x.textY = 0.43f + r.nextFloat() * 0.06f;
        x.hue = (r.nextFloat() - 0.5f) * 20f;
        int[] p = PAL[x.style][x.pal];
        x.top = shift(p[0], x.hue);
        x.bottom = shift(p[1], x.hue);
        x.accent = shift(p[2], x.hue);
        x.text = p[3];
        recent.add(x.sig());
        while (recent.size() > 400) recent.remove(0);
        StringBuilder b = new StringBuilder();
        for (String s : recent) {
            if (s.isEmpty()) continue;
            if (b.length() > 0) b.append(';');
            b.append(s);
        }
        Prefs.put(c, Prefs.RECIPES, b.toString());
        return x;
    }

    static int shift(int c, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + deg + 360f) % 360f;
        return Color.HSVToColor(Color.alpha(c), hsv);
    }
}
