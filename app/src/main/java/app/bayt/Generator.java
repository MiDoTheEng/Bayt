package app.bayt;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Poem in, finished Short out: voice → timeline → audio mix → frames → MP4 → saved to Movies/Bayt. */
final class Generator {
    static final int FPS = 30;
    static final double MAX_SECONDS = 175;   // Shorts can be up to 3 minutes; keep a margin

    interface Listener {
        void onStatus(String text, float progress, Bitmap preview);
    }

    static final class Result {
        Uri uri;
        String title, description;
        double seconds;
        String look;
    }

    private final Context c;
    private final Poem poem;
    private final Listener l;
    volatile boolean cancelled;
    private Nature.Photo naturePhoto;

    Generator(Context c, Poem poem, Listener l) {
        this.c = c.getApplicationContext();
        this.poem = poem;
        this.l = l;
    }

    boolean newTake = false;   // re-record the voice instead of reusing the saved recording

    Result run() throws Exception {
        Tts.fresh = newTake;
        Renderer.setWide(false);   // planning (screen-sized parts) is always done for the Shorts frame
        try { return runInner(); } finally { Tts.fresh = false; Renderer.setWide(false); }
    }

    private Result runInner() throws Exception {
        if (poem.story) return runStory();
        if (poem.hadith) return runHadith();
        if (poem.quote) return runQuote();
        if (poem.isQuran()) return runQuran();
        // ---- 1. voice
        final boolean silent = silentPref();
        List<float[]> clips = new ArrayList<>();
        List<Integer> types = new ArrayList<>();
        int steps = poem.verses.size() + (poem.hook.isEmpty() ? 0 : 1) + 1;
        int done = 0;
        if (!poem.hook.isEmpty() && !silent) {
            status("Recording the intro…", 0.02f + 0.3f * done++ / steps);
            clips.add(clip(Tts.speak(c, poem.hook, "", false)));
            types.add(Timeline.HOOK);
        }
        // The whole poem is recited in ONE recording (one breath, one delivery, no breaks); the verses are then
        // found in it at the pauses. (Settings can switch back to one recording per verse.)
        final boolean oneTake = !silent && !Prefs.s(c, Prefs.ONE_TAKE, "yes").equals("no");
        int verseBlock = -1;
        int[] verseCuts = null;
        if (oneTake) {
            checkCancel();
            status("Reciting the whole poem in one take…", 0.06f);
            float[] all = AudioTools.stretch(clip(Tts.speakPoem(c, poem.verses)), Prefs.speed(c));
            List<String> vt = new ArrayList<>();
            for (Poem.Verse v : poem.verses) vt.add(v.a + " " + v.b);
            verseCuts = cutsAtPauses(all, vt, true);
            verseBlock = clips.size();
            clips.add(all);
            types.add(Timeline.VERSE);
            done += poem.verses.size();
        } else for (int i = 0; i < poem.verses.size(); i++) {
            checkCancel();
            status("Reciting verse " + (i + 1) + " of " + poem.verses.size() + "…", 0.02f + 0.3f * done++ / steps);
            Poem.Verse v = poem.verses.get(i);
            clips.add(silent ? silence(readSeconds(v.a) + (v.b.isEmpty() ? 0 : 0.6 + readSeconds(v.b)))
                    : AudioTools.stretch(clip(Tts.speak(c, v.a, v.b, true)), Prefs.speed(c)));
            types.add(Timeline.VERSE);
        }
        checkCancel();
        status("Recording the meaning…", 0.02f + 0.3f * done / steps);
        clips.add(silent ? silence(Math.max(4.5, poem.wordCount(poem.meaning) * 0.42))
                : AudioTools.stretch(clip(Tts.speak(c, poem.meaning, "", false)), Math.min(Prefs.speed(c), 1.08f)));
        types.add(Timeline.MEANING);

        // ---- 2. look + timeline
        String[] fonts = fontList();
        Recipe rc = Recipe.random(c, fonts);
        rc.poetryLook(c);
        poem.bgSeed = rc.style == Recipe.SCENE ? rc.seed : 0;
        Random r = new Random(rc.seed);
        Timeline tl = new Timeline();
        List<Double> clipStart = new ArrayList<>();
        double t = 0.15;   // poetry from the first second
        int verseIdx = 0;
        for (int i = 0; i < clips.size(); i++) {
            float[] x = clips.get(i);
            int type = types.get(i);
            clipStart.add(t);
            double clipEnd = t + (double) x.length / AudioTools.SR;
            if (i == verseBlock) {
                // one recording: every verse is a piece of it, shown exactly while it is recited
                for (int k = 0; k < poem.verses.size(); k++) {
                    Poem.Verse v = poem.verses.get(k);
                    Timeline.Seg s = new Timeline.Seg();
                    s.type = Timeline.VERSE;
                    s.index = verseIdx++;
                    s.start = t + (double) verseCuts[k] / AudioTools.SR;
                    s.end = t + (double) verseCuts[k + 1] / AudioTools.SR;
                    if (v.b.isEmpty()) s.split = s.end;
                    else {
                        float[] part = java.util.Arrays.copyOfRange(x, verseCuts[k], Math.max(verseCuts[k] + 1, verseCuts[k + 1]));
                        double la = Poem.key(v.a).length(), lb = Poem.key(v.b).length();
                        s.split = s.start + (double) AudioTools.splitPoint(part, la / Math.max(1, la + lb)) / AudioTools.SR;
                    }
                    tl.segs.add(s);
                }
            } else {
                Timeline.Seg s = new Timeline.Seg();
                s.type = type;
                s.start = t;
                s.end = clipEnd;
                if (type == Timeline.VERSE) {
                    Poem.Verse v = poem.verses.get(verseIdx);
                    s.index = verseIdx++;
                    if (v.b.isEmpty()) s.split = s.end;
                    else {
                        double la = Poem.key(v.a).length(), lb = Poem.key(v.b).length();
                        double ratio = la / Math.max(1, la + lb);
                        s.split = silent ? t + readSeconds(v.a) + 0.3
                                : t + (double) AudioTools.splitPoint(x, ratio) / AudioTools.SR;
                    }
                }
                tl.segs.add(s);
            }
            t = clipEnd;
            boolean nextIsMeaning = i + 1 < clips.size() && types.get(i + 1) == Timeline.MEANING;
            if (i + 1 < clips.size()) t += type == Timeline.HOOK ? 0.55 : nextIsMeaning ? 0.8 : 0.6 + r.nextDouble() * 0.25;
        }
        double total = t + 1.4;
        if (total > MAX_SECONDS)
            throw new Exception("This would be " + (int) total + " seconds — too long for a Short. Remove some verses.");
        tl.finish(total);

        // ---- 3. audio mix
        checkCancel();
        status("Mixing the sound…", 0.34f);
        int n = (int) (total * AudioTools.SR);
        float[] mix = new float[n];
        for (int i = 0; i < clips.size(); i++) {
            float[] x = clips.get(i);
            int off = (int) (clipStart.get(i) * AudioTools.SR);
            for (int k = 0; k < x.length && off + k < n; k++) mix[off + k] += x[k];
        }
        return produce(rc, tl, mix, Prefs.s(c, Prefs.AMBIENCE), Prefs.s(c, Prefs.HANDLE));
    }

    /** Ambience, AAC, frames, MP4, save. Shared by poetry and Quran. */
    private Result produce(Recipe rc, Timeline tl, float[] mix, String amb, String handle) throws Exception {
        double total = tl.total;
        int n = mix.length;
        if (!amb.equals("none")) {   // (no allocation at all when there is no background sound)
            float[] bg = AudioTools.ambience(amb, n, rc.seed);
            float level = amb.equals("wind") ? 0.05f : 0.045f;
            int fadeIn = AudioTools.SR, fadeOut = (int) (AudioTools.SR * 1.3);
            for (int i = 0; i < n; i++) {
                float env = Math.min(1f, (float) i / fadeIn) * Math.min(1f, (float) (n - i) / fadeOut);
                mix[i] += bg[i] * level * env;
            }
        }
        float peak = 0;
        for (float v : mix) peak = Math.max(peak, Math.abs(v));
        float g = peak > 0.97f ? 0.97f / peak : 1f;
        short[] pcm = new short[n];
        for (int i = 0; i < n; i++) pcm[i] = (short) Math.max(-32767, Math.min(32767, mix[i] * g * 32767));
        AudioTools.Aac aac = AudioTools.encodeAac(pcm);

        // ---- 4. video
        File out = new File(c.getCacheDir(), "render.mp4");
        if (out.exists()) out.delete();
        // over 3 minutes it can't be a Short: make a normal (landscape 16:9) YouTube video instead
        Renderer.setWide(total > 180 || poem.fullSurah);   // a whole surah is always a normal video, even a short surah
        Renderer rd = new Renderer(c, rc, tl, poem, handle);
        if (storyPhotos != null && !storyPhotos.isEmpty()) rd.setGallery(storyPhotos);
        else if (naturePhoto != null) rd.setPhoto(naturePhoto);
        Bitmap frame = Bitmap.createBitmap(Renderer.W, Renderer.H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(frame);
        int frames = (int) Math.ceil(total * FPS);
        VideoEncoder ve = VideoEncoder.open(out, aac, Renderer.wide);
        boolean ok = false;
        try {
            for (int f = 0; f < frames; f++) {
                if (cancelled) throw new InterruptedException();
                double ft = (double) f / FPS;
                rd.draw(cv, ft);
                ve.frame(frame, (long) f * 1_000_000_000L / FPS);
                if (f % 15 == 0) {
                    Bitmap pv = Renderer.wide ? Bitmap.createScaledBitmap(frame, 480, 270, true)
                            : Bitmap.createScaledBitmap(frame, 270, 480, true);
                    l.onStatus("Drawing the video… " + (int) (100f * f / frames) + "%", 0.36f + 0.6f * f / frames, pv);
                }
            }
            ve.finish();
            ok = true;
        } finally {
            if (!ok) ve.release();
            frame.recycle();
        }

        // ---- 5. save
        status("Saving…", 0.98f);
        String name = "Bayt_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        Uri uri = saveToMovies(out, name);
        out.delete();

        Result res = new Result();
        res.uri = uri;
        res.title = poem.title;
        res.description = poem.fullDescription();
        res.seconds = total;
        res.look = rc.sig();
        addHistory(c, poem, res);
        status("Done", 1f);
        return res;
    }

    /** Quran: Al-Minshawi's own recitation, never sped up, no background sound. */
    static final double QURAN_MAX = 59.0;
    static final double FULL_MAX = 15 * 60;   // whole-surah videos: memory and file size stay safe up to 15 minutes
    private static final double GAP = 0.45, LEAD = 0.15, TAIL = 1.2;

    /** One stretch of recitation: an ayah (or part of it, from word w0 to w1) or the basmala. */
    static final class Piece {
        int s, a, w0, w1;      // w1 = -1: to the end of the ayah
        double t0, t1;         // seconds inside the (trimmed) recording; t1 = -1: to the end
        boolean basmala;

        JSONObject json() throws Exception {
            return new JSONObject().put("s", s).put("a", a).put("w0", w0).put("w1", w1).put("t0", t0).put("t1", t1).put("b", basmala);
        }

        static Piece of(JSONObject j) {
            Piece p = new Piece();
            p.s = j.optInt("s"); p.a = j.optInt("a"); p.w0 = j.optInt("w0"); p.w1 = j.optInt("w1", -1);
            p.t0 = j.optDouble("t0", 0); p.t1 = j.optDouble("t1", -1); p.basmala = j.optBoolean("b");
            return p;
        }
    }

    private int[] nextPos;   // where this reciter continues next time (saved after the video is made)

    private Result runQuran() throws Exception {
        poem.verses.clear();
        String folder = poem.reciter.isEmpty() ? Quran.RECITERS[0][0] : poem.reciter;
        List<Piece> pieces = new ArrayList<>();
        boolean ranged = !poem.fullSurah && poem.rangeTo > 0;
        boolean fresh = poem.pieces.isEmpty() && !poem.fullSurah && !ranged;
        if (poem.fullSurah) {   // the whole surah, every ayah, no time limit (up to FULL_MAX)
            int s = poem.quranSurah;
            if (Quran.needsBasmala(s, 1)) { Piece b = new Piece(); b.s = s; b.a = 1; b.w1 = -1; b.t1 = -1; b.basmala = true; pieces.add(b); }
            for (int a = 1; a <= Quran.COUNTS[s - 1]; a++) { Piece p = new Piece(); p.s = s; p.a = a; p.w1 = -1; p.t1 = -1; pieces.add(p); }
            Quran.describe(poem, s, 1, s, Quran.COUNTS[s - 1], false);
        } else if (ranged) {   // exactly the ayat asked for, whatever the length
            int s = poem.quranSurah, a0 = poem.quranFrom, a1 = Math.min(poem.rangeTo, Quran.COUNTS[s - 1]);
            if (Quran.needsBasmala(s, a0)) { Piece b = new Piece(); b.s = s; b.a = 1; b.w1 = -1; b.t1 = -1; b.basmala = true; pieces.add(b); }
            for (int a = a0; a <= a1; a++) { Piece p = new Piece(); p.s = s; p.a = a; p.w1 = -1; p.t1 = -1; pieces.add(p); }
            Quran.describe(poem, s, a0, s, a1, false);
        } else if (fresh) {
            pieces = plan(folder);
            JSONArray arr = new JSONArray();
            for (Piece p : pieces) arr.put(p.json());
            poem.pieces = arr.toString();
        } else {
            JSONArray arr = new JSONArray(poem.pieces);
            for (int i = 0; i < arr.length(); i++) pieces.add(Piece.of(arr.getJSONObject(i)));
        }
        Recipe rc = quranLook();
        Timeline tl = new Timeline();
        List<float[]> placed = new ArrayList<>();
        List<Double> starts = new ArrayList<>();
        double t = addPieces(folder, pieces, tl, placed, starts, LEAD, 0.12f, 0.32f);
        poem.description = poem.description.replaceAll("\\nالتلاوة:.*", "") + "\n" + Quran.credit(c, folder);
        boolean longOk = poem.fullSurah || ranged;
        double total = longOk ? t - GAP + TAIL : Math.min(QURAN_MAX, t - GAP + TAIL);
        if (longOk && total > FULL_MAX)
            throw new Exception("This is " + Math.round(total / 60) + " minutes with this reciter. Videos can be up to "
                    + (int) (FULL_MAX / 60) + " minutes for now — choose fewer ayat.");
        if (poem.fullSurah || (ranged && total > 180)) {
            // a new nature scene every ~40 seconds
            if (naturePhoto != null || Prefs.s(c, Prefs.Q_BG, "nature").equals("nature")) {
                int want = (int) Math.max(2, Math.min(16, Math.round(total / 40)));
                List<Nature.Photo> g = new ArrayList<>();
                if (naturePhoto != null) g.add(naturePhoto);
                Random rr = new Random(rc.seed + 7);
                for (int i = g.size(); i < want; i++) {
                    checkCancel();
                    status("Finding nature scene " + (i + 1) + " of " + want + "…", 0.33f);
                    try { g.add(Nature.fetch(c, rr)); } catch (Exception e) { break; }
                }
                if (g.size() > 1) storyPhotos = g;
            }
        }
        VideoEncoder.longVideo = poem.fullSurah || total > 180;
        Result r;
        try {
            r = finishQuran(rc, tl, placed, starts, total, Prefs.s(c, Prefs.Q_HANDLE));
        } finally {
            VideoEncoder.longVideo = false;
        }
        if (fresh && nextPos != null) Quran.savePosition(c, folder, nextPos[0], nextPos[1], nextPos[2], nextPos[3]);
        if (ranged && poem.rangeTo < Quran.COUNTS[poem.quranSurah - 1])   // the next video continues after the range
            Quran.savePosition(c, folder, poem.quranSurah, poem.rangeTo + 1, 0, 0);
        return r;
    }

    /**
     * From the start position, takes whole ayat while the video stays within 59 seconds. If the next ayah doesn't fit,
     * it stops inside it at a pause (preferably a waqf sign) and remembers that word for next time.
     */
    private List<Piece> plan(String folder) throws Exception {
        int s = poem.quranSurah, a = poem.quranFrom, w = poem.startWord;
        double off = poem.startOffsetMs / 1000.0;
        List<Piece> out = new ArrayList<>();
        double used = LEAD + TAIL;
        int lastBasmalaSurah = -1;
        boolean partialEnd = false;
        int endS = s, endA = a;
        while (true) {
            checkCancel();
            if (a == 1 && w == 0 && Quran.needsBasmala(s, 1) && lastBasmalaSurah != s) {
                double len = qclip(Quran.audio(c, folder, 1, 1)).length / (double) AudioTools.SR;
                double gap = out.isEmpty() ? 0 : GAP;
                if (used + gap + len > QURAN_MAX) break;
                Piece b = new Piece();
                b.s = s; b.a = 1; b.w1 = -1; b.t1 = -1; b.basmala = true;
                out.add(b);
                used += gap + len;
                lastBasmalaSurah = s;
            }
            status("Measuring " + Quran.surahTitle(s) + " " + a + "…", 0.01f + 0.1f * Math.min(1, (float) (used / QURAN_MAX)));
            float[] x = qclip(Quran.audio(c, folder, s, a));
            double len = x.length / (double) AudioTools.SR;
            double gap = out.isEmpty() ? 0 : GAP;
            double remain = len - off;
            if (used + gap + remain <= QURAN_MAX) {
                Piece p = new Piece();
                p.s = s; p.a = a; p.w0 = w; p.w1 = -1; p.t0 = off; p.t1 = -1;
                out.add(p);
                used += gap + remain;
                endS = s; endA = a;
                w = 0; off = 0;
                a++;
                if (a > Quran.COUNTS[s - 1]) {   // end of the surah: stop here; the next video starts the next surah
                    s = s % 114 + 1;
                    a = 1;
                    break;
                }
                continue;
            }
            // the ayah doesn't fit whole. If it could fit in a video on its own, stop before it and start
            // the next video with it. Only an ayah too long for any video is cut at a pause.
            double avail = QURAN_MAX - used - gap;
            boolean tooLongForAnyVideo = len > QURAN_MAX - LEAD - TAIL;
            boolean haveSomething = false;
            for (Piece q : out) if (!q.basmala) { haveSomething = true; break; }
            if (haveSomething && !tooLongForAnyVideo) break;
            if (avail >= 2.5) {
                double[] cut = cutInside(x, Quran.text(c, s, a), w, off, avail);
                if (cut != null) {
                    Piece p = new Piece();
                    p.s = s; p.a = a; p.w0 = w; p.w1 = (int) cut[0]; p.t0 = off; p.t1 = cut[1];
                    out.add(p);
                    endS = s; endA = a;
                    partialEnd = true;
                    // next video starts from the following ayah (the rest of this one is skipped)
                    w = 0;
                    off = 0;
                    a++;
                    if (a > Quran.COUNTS[s - 1]) { s = s % 114 + 1; a = 1; }
                }
            }
            break;
        }
        Piece first = null;
        for (Piece p : out) if (!p.basmala) { first = p; break; }
        if (first == null) throw new Exception("Couldn't fit any recitation into 59 seconds from this ayah. Try the next ayah.");
        nextPos = new int[]{s, a, w, (int) Math.round(off * 1000)};
        poem.quranSurah = first.s;
        poem.quranFrom = first.a;
        poem.quranTo = endA;
        Quran.describe(poem, first.s, first.a, endS, endA, partialEnd);
        return out;
    }

    /** Finds where to stop inside an ayah: {word index, seconds}. Prefers waqf signs, then any pause between words. */
    private double[] cutInside(float[] x, String text, int w0, double off, double avail) {
        String[] tok = text.trim().split("\\s+");
        int n = tok.length;
        if (n - w0 < 3) return null;
        int[] cum = new int[n + 1];
        for (int i = 0; i < n; i++) cum[i + 1] = cum[i] + Poem.key(tok[i]).length();
        double len = x.length / (double) AudioTools.SR;
        double span = Math.max(1, cum[n] - cum[w0]);
        for (int pass = 0; pass < 2; pass++) {
            for (int i = n - 1; i > w0 + 1; i--) {
                boolean waqf = tok[i - 1].matches(".*[\\u06D6-\\u06DC]$");
                if (pass == 0 && !waqf) continue;
                double est = off + (len - off) * (cum[i] - cum[w0]) / span;
                int e = (int) (est * AudioTools.SR), win = (int) (1.2 * AudioTools.SR);
                double at = AudioTools.nearestPause(x, e - win, e + win, e) / (double) AudioTools.SR;
                if (at - off <= avail && at - off >= 2.0) return new double[]{i, at};
            }
        }
        return null;
    }

    /** Adds the pieces' audio and on-screen text (split into screen-sized parts at the reciter's pauses). */
    private double addPieces(String folder, List<Piece> pieces, Timeline tl, List<float[]> placed, List<Double> starts,
                             double t, float p0, float p1) throws Exception {
        for (int pi = 0; pi < pieces.size(); pi++) {
            checkCancel();
            Piece pc = pieces.get(pi);
            status("Preparing the recitation " + (pi + 1) + " of " + pieces.size() + "…", p0 + (p1 - p0) * pi / pieces.size());
            float[] full = qclip(pc.basmala ? Quran.audio(c, folder, 1, 1) : Quran.audio(c, folder, pc.s, pc.a));
            int i0 = (int) Math.max(0, Math.min(full.length, pc.t0 * AudioTools.SR));
            int i1 = pc.t1 < 0 ? full.length : (int) Math.max(i0, Math.min(full.length, pc.t1 * AudioTools.SR));
            float[] x = java.util.Arrays.copyOfRange(full, i0, i1);
            if (x.length < AudioTools.SR / 4) continue;
            int fade = Math.min(x.length / 4, AudioTools.SR / 20);   // soft edges on cuts: no clicks
            if (pc.t0 > 0) for (int k = 0; k < fade; k++) x[k] *= (float) k / fade;
            if (pc.t1 >= 0) for (int k = 0; k < fade; k++) x[x.length - 1 - k] *= (float) k / fade;

            String text;
            if (pc.basmala) text = Quran.BASMALA;
            else {
                String[] tok = Quran.text(c, pc.s, pc.a).trim().split("\\s+");
                int w1 = pc.w1 < 0 ? tok.length : Math.min(tok.length, pc.w1);
                StringBuilder b = new StringBuilder();
                for (int k = Math.max(0, pc.w0); k < w1; k++) { if (b.length() > 0) b.append(' '); b.append(tok[k]); }
                text = b.toString();
                if (pc.w1 < 0) text += " ﴿" + Quran.digits(pc.a) + "﴾";
            }
            List<String> parts = Renderer.chunk(c, text, poem.translations.isEmpty() ? Renderer.Q_MAX_LINES : 3);
            int letters = 0;
            for (String p : parts) letters += Math.max(1, Poem.key(p).length());
            // translations of this piece, split across the screens in the same proportion as the Arabic
            List<List<String>> trParts = new ArrayList<>();
            for (String ed : poem.translations) {
                try {
                    String trText = pc.basmala ? Quran.translation(c, ed, 1, 1) : Quran.translation(c, ed, pc.s, pc.a);
                    String[] tw = trText.trim().split("\\s+");
                    double f0 = 0, f1 = 1;
                    if (!pc.basmala && (pc.w0 > 0 || pc.w1 >= 0)) {
                        String[] at = Quran.text(c, pc.s, pc.a).trim().split("\\s+");
                        f0 = pc.w0 / (double) at.length;
                        f1 = (pc.w1 < 0 ? at.length : pc.w1) / (double) at.length;
                    }
                    int a0 = (int) Math.round(f0 * tw.length), a1 = (int) Math.round(f1 * tw.length);
                    List<String> split = new ArrayList<>();
                    int acc2 = 0;
                    for (int k = 0; k < parts.size(); k++) {
                        int from = a0 + (int) Math.round((a1 - a0) * (double) acc2 / letters);
                        acc2 += Math.max(1, Poem.key(parts.get(k)).length());
                        int to = a0 + (int) Math.round((a1 - a0) * (double) acc2 / letters);
                        StringBuilder sb = new StringBuilder();
                        for (int q = from; q < to && q < tw.length; q++) { if (sb.length() > 0) sb.append(' '); sb.append(tw[q]); }
                        split.add(sb.toString());
                    }
                    trParts.add(split);
                } catch (Exception ignored) { }
            }
            int prevCut = 0, acc = 0;
            for (int k = 0; k < parts.size(); k++) {
                acc += Math.max(1, Poem.key(parts.get(k)).length());
                int cut;
                if (k == parts.size() - 1) cut = x.length;
                else {
                    int target = (int) ((long) x.length * acc / letters);
                    int span = x.length / 8;
                    cut = AudioTools.nearestPause(x, target - span, target + span, target);
                    cut = Math.max(prevCut + AudioTools.SR / 2, Math.min(x.length - AudioTools.SR / 2, cut));
                }
                Timeline.Seg sg = new Timeline.Seg();
                sg.type = Timeline.VERSE;
                sg.index = poem.verses.size();
                sg.start = t + (double) prevCut / AudioTools.SR;
                sg.end = t + (double) cut / AudioTools.SR;
                sg.split = sg.end;
                tl.segs.add(sg);
                Poem.Verse pv = new Poem.Verse(parts.get(k), "");
                for (List<String> sp : trParts) pv.tr.add(k < sp.size() ? sp.get(k) : "");
                poem.verses.add(pv);
                prevCut = cut;
            }
            placed.add(x);
            starts.add(t);
            t += (double) x.length / AudioTools.SR + GAP;
        }
        return t;
    }

    /** An Arabic quote: only the quote and who said it, over a calm photo. No voice. */
    private Result runQuote() throws Exception {
        poem.verses.clear();
        poem.verses.add(new Poem.Verse(poem.qText, ""));
        Recipe rc = Recipe.random(c, fontList());
        if (rc.anim == Recipe.A_WIPE) rc.anim = Recipe.A_FADE;
        rc.particles = 0;
        naturePhoto = null;
        poem.description = poem.description.replaceAll("(?s)\\n\\nالصورة:.*$", "");
        if (poem.qPick >= 0 && poem.qPick < poem.qCands.size()) {   // the photo chosen on the review screen
            status("Loading the photo…", 0.02f);
            ImageFinder.Cand cd = poem.qCands.get(poem.qPick);
            java.io.File f = ImageFinder.fetch(c, cd);
            android.graphics.Bitmap bm = f == null ? null : Nature.load(f);
            if (bm == null) throw new Exception("Couldn't load the chosen photo. Pick another one (Next photo) and try again.");
            naturePhoto = new Nature.Photo();
            naturePhoto.bitmap = bm;
            rc.style = Recipe.NATURE;
            rc.text = 0xFFFFFFFF;
            rc.accent = 0xFFF3D9A4;
            if (!ImageFinder.own(cd.credit)) poem.description += "\n\nالصورة: " + cd.credit;   // your own photo: no credit
        }   // else: a drawn background (the recipe's own style)
        // long enough to read it calmly (twice), never shorter than 9 s
        int words = poem.qText.split("\\s+").length;
        double total = Math.max(9.0, Math.min(30.0, 4.5 + words * 0.6));
        Timeline tl = new Timeline();
        Timeline.Seg sg = new Timeline.Seg();
        sg.type = Timeline.QUOTE;
        sg.index = 0;
        sg.start = 0;
        sg.end = total - 0.6;
        sg.split = sg.end;
        tl.segs.add(sg);
        tl.finish(total);
        float[] mix = new float[(int) (total * AudioTools.SR)];   // silent
        Result r = produce(rc, tl, mix, "none", Prefs.s(c, Prefs.S_HANDLE));
        Quotes.markUsed(c, poem);
        return r;
    }

    /**
     * Hadith: the exact diacritized text, one recording per part. Every part is checked by ear (Gemini compares the
     * recording with the written tashkeel) and re-recorded when a word is off; the best take is used.
     */
    private Result runHadith() throws Exception {
        poem.verses.clear();
        Recipe rc = quranLook();
        boolean withTr = !poem.translations.isEmpty();
        List<String> parts = Hadith.parts(c, poem.hText, withTr ? 3 : Renderer.Q_MAX_LINES);
        if (parts.isEmpty()) throw new Exception("This hadith has no text.");
        List<List<String>> tr = Hadith.splitTranslations(poem, parts);
        // the whole hadith in ONE recording (checked by ear, best of 3 takes); each part is shown while it is said
        Hadith.Take tk = Hadith.record(c, poem.hText, false, s -> status(s + "…", 0.1f));
        checkCancel();
        StringBuilder doubts = new StringBuilder();
        if (tk.issues != null) for (String x : tk.issues) doubts.append(doubts.length() > 0 ? "\n" : "").append(x);
        float[] voice = clip(tk.pcm);
        int[] cut = cutsAtPauses(voice, parts, false);
        Timeline tl = new Timeline();
        List<float[]> placed = new ArrayList<>();
        List<Double> starts = new ArrayList<>();
        double t0 = 0.25;
        for (int k = 0; k < parts.size(); k++) {
            Timeline.Seg sg = new Timeline.Seg();
            sg.type = Timeline.VERSE;
            sg.index = poem.verses.size();
            sg.start = t0 + (double) cut[k] / AudioTools.SR;
            sg.end = t0 + (double) cut[k + 1] / AudioTools.SR;
            sg.split = sg.end;
            tl.segs.add(sg);
            Poem.Verse v = new Poem.Verse(parts.get(k), "");
            for (List<String> sp : tr) v.tr.add(k < sp.size() ? sp.get(k) : "");
            poem.verses.add(v);
        }
        placed.add(voice);
        starts.add(t0);
        double t = t0 + (double) voice.length / AudioTools.SR + 0.3;
        poem.hIssues = doubts.toString();
        double total = t - 0.3 + 1.4;
        if (total > Hadith.MAX_SECONDS + 0.5)
            throw new Exception("This hadith takes " + (int) total + " seconds when read calmly — too long for a Short. "
                    + "Pick another one (the recordings are kept if you come back to it).");
        Result r = finishQuran(rc, tl, placed, starts, total, Prefs.s(c, Prefs.H_HANDLE));
        Hadith.markUsed(c, poem);
        return r;
    }

    /** Strange-but-true story: narration in English or Arabic, photos from the article, big subtitles. */
    private Result runStory() throws Exception {
        poem.verses.clear();
        Recipe rc = Recipe.random(c, new String[0]);
        rc.anim = Recipe.A_SCALE;
        poem.description = poem.description.replaceAll("\\n\\n(Photos|الصور|Photo|الصورة):[\\s\\S]*$", "");
        status("Getting photos of the story…", 0.01f);
        List<Nature.Photo> photos = Story.images(c, poem, 5);   // pictures of the story itself — never unrelated nature
        if (photos.isEmpty()) {
            status("No pictures found for this story — using a plain dark design…", 0.03f);
            if (rc.style == Recipe.PARCH) rc.style = Recipe.NIGHT;
        }
        if (!photos.isEmpty()) {
            rc.style = Recipe.NATURE;
            rc.text = 0xFFFFFFFF;
            rc.accent = 0xFFFFD27A;
            StringBuilder cr = new StringBuilder();
            for (Nature.Photo ph : photos) {
                if (ph.photographer.isEmpty()) continue;
                if (cr.length() > 0) cr.append("; ");
                cr.append(ph.photographer);
            }
            if (cr.length() > 0) poem.description += "\n\n" + (poem.lang.equals("ar") ? "الصور: " : "Photos: ") + cr;
        }
        poem.spoken = Story.parts(poem.meaning);
        if (poem.spoken.isEmpty()) throw new Exception("Write the story first.");
        // The whole story is read in ONE recording (natural flow, no breaks between sentences);
        // the subtitles then follow the voice, each one switching at the pause nearest to where its words start.
        status("Narrating the story…", 0.06f);
        float speed = Math.min(Prefs.speed(c), 1.15f);
        float[] voice = AudioTools.stretch(clip(Tts.story(c, poem.meaning.trim(), poem.lang)), speed);
        checkCancel();
        int parts = poem.spoken.size();
        int[] cut = cutsAtPauses(voice, poem.spoken, false);
        double t0 = 0.1;
        Timeline tl = new Timeline();
        for (int k = 0; k < parts; k++) {
            Timeline.Seg sg = new Timeline.Seg();
            sg.type = Timeline.STORY;
            sg.index = k;
            sg.start = t0 + (double) cut[k] / AudioTools.SR;
            sg.end = t0 + (double) cut[k + 1] / AudioTools.SR;
            sg.split = sg.end;
            tl.segs.add(sg);
        }
        double total = t0 + (double) voice.length / AudioTools.SR + 1.0;
        if (total > MAX_SECONDS) throw new Exception("The story is too long for a Short — shorten the script.");
        tl.finish(total);
        // subtitles follow each other with no gap: each shows until the next one starts
        for (Timeline.Seg sg : tl.segs) { sg.showStart = sg.start - 0.03; sg.showEnd = sg.end; }
        int n = (int) (total * AudioTools.SR);
        float[] mix = new float[n];
        int off = (int) (t0 * AudioTools.SR);
        for (int k = 0; k < voice.length && off + k < n; k++) mix[off + k] = voice[k];
        storyPhotos = photos;
        Result r = produce(rc, tl, mix, Prefs.s(c, Prefs.AMBIENCE), Prefs.s(c, Prefs.S_HANDLE));
        Story.markUsed(c, poem.sourceTitle);
        return r;
    }

    /** Weight of a piece of text for timing: its letters, plus a breath for a full stop or comma at its end. */
    private static double textWeight(String p) {
        p = p.trim();
        double w = p.replaceAll("[\\s\\p{Punct}،؛؟«»\\u064B-\\u0652\\u0670]", "").length() + 1;
        if (p.matches("(?s).*[.!?؟؛:]$")) w += 9;
        else if (p.matches("(?s).*[,،]$")) w += 4;
        return w;
    }

    /**
     * Where each piece of one continuous recording starts (sample index), pieces.size()+1 values: the position expected
     * from the text, moved to the nearest pause (or the longest pause, for verses, which have a clear breath between them).
     */
    private static int[] cutsAtPauses(float[] voice, List<String> pieces, boolean longest) {
        int n = pieces.size();
        double[] w = new double[n];
        double sum = 0;
        for (int k = 0; k < n; k++) { w[k] = textWeight(pieces.get(k)); sum += w[k]; }
        int[] cut = new int[n + 1];
        cut[n] = voice.length;
        double acc = 0;
        int win = (int) ((longest ? 1.2 : 0.6) * AudioTools.SR);
        for (int k = 1; k < n; k++) {
            acc += w[k - 1];
            int target = (int) (voice.length * acc / sum);
            int lo = Math.max(cut[k - 1] + AudioTools.SR / 3, target - win);
            int hi = Math.min(voice.length - AudioTools.SR / 3, target + win);
            if (hi <= lo) cut[k] = Math.min(voice.length - 1, Math.max(cut[k - 1] + 1, target));
            else cut[k] = longest ? AudioTools.longestPause(voice, lo, hi, target) : AudioTools.nearestPause(voice, lo, hi, target);
        }
        return cut;
    }

    private List<Nature.Photo> storyPhotos;

    private Recipe quranLook() {
        Recipe rc = Recipe.random(c, new String[0]);
        if (rc.anim == Recipe.A_WIPE) rc.anim = Recipe.A_FADE;
        poem.description = poem.description.replaceAll("\\n\\nالصورة:.*$", "");
        if (Prefs.s(c, Prefs.Q_BG, "nature").equals("nature")) {
            status("Finding a nature scene…", 0.01f);
            try {
                naturePhoto = Nature.fetch(c, new Random(rc.seed));
                rc.style = Recipe.NATURE;
                rc.text = 0xFFFFFFFF;
                rc.accent = 0xFFF3D9A4;
                if (!naturePhoto.photographer.isEmpty())
                    poem.description += "\n\nالصورة: " + naturePhoto.photographer;
            } catch (Exception e) {
                naturePhoto = null;   // fall back to a classic design
            }
        }
        return rc;
    }

    /** Whole ayat from..to (used by Tafsir), with the selected reciter. */
    private double addRecitation(int s, int from, int to, boolean basmala, Timeline tl, List<float[]> placed, List<Double> starts,
                                 double t, float p0, float p1) throws Exception {
        List<Piece> pieces = new ArrayList<>();
        if (basmala) { Piece b = new Piece(); b.s = s; b.a = 1; b.w1 = -1; b.t1 = -1; b.basmala = true; pieces.add(b); }
        for (int a = from; a <= to; a++) { Piece p = new Piece(); p.s = s; p.a = a; p.w1 = -1; p.t1 = -1; pieces.add(p); }
        return addPieces(Quran.currentReciter(c), pieces, tl, placed, starts, t, p0, p1);
    }

    private Result finishQuran(Recipe rc, Timeline tl, List<float[]> placed, List<Double> starts, double totalSec, String handle)
            throws Exception {
        if (totalSec > MAX_SECONDS && !poem.fullSurah && poem.rangeTo <= 0)
            throw new Exception("This would be " + (int) totalSec + " seconds — too long for a Short (max about 3 minutes). Choose fewer ayat.");
        tl.finish(totalSec);
        checkCancel();
        status("Preparing the sound…", 0.34f);
        int n = (int) (totalSec * AudioTools.SR);
        float[] mix = new float[n];
        for (int i = 0; i < placed.size(); i++) {
            float[] x = placed.get(i);
            int off = (int) (starts.get(i) * AudioTools.SR);
            for (int k = 0; k < x.length && off + k < n; k++) mix[off + k] += x[k];
            placed.set(i, null);   // free memory as we go (long surahs)
        }
        return produce(rc, tl, mix, "none", handle);
    }

    private float[] qclip(Tts.Pcm p) {
        float[] x = AudioTools.trim(AudioTools.toFloat(p));
        AudioTools.normalize(x);
        return x;
    }

    /** Records the whole poem at once and splits it into one clip per verse at the longest pauses. */
    private List<float[]> poemClips() throws Exception {
        status("Reciting the verses…", 0.05f);
        List<Poem.Verse> vs = poem.verses;
        float[] all = clip(Tts.speakPoem(c, vs));
        List<float[]> out = new ArrayList<>();
        if (vs.size() == 1) { out.add(AudioTools.stretch(all, Prefs.speed(c))); return out; }
        int total = 0;
        int[] cum = new int[vs.size() + 1];
        for (int i = 0; i < vs.size(); i++) {
            cum[i + 1] = cum[i] + Math.max(1, Poem.key(vs.get(i).a).length() + Poem.key(vs.get(i).b).length());
        }
        total = cum[vs.size()];
        int prev = 0;
        for (int i = 0; i < vs.size(); i++) {
            int end;
            if (i == vs.size() - 1) end = all.length;
            else {
                int target = (int) ((long) all.length * cum[i + 1] / total);
                int span = all.length / Math.max(6, vs.size() * 3);
                end = AudioTools.longestPause(all, Math.max(prev + AudioTools.SR, target - span), Math.min(all.length - AudioTools.SR, target + span), target);
            }
            float[] x = AudioTools.trim(java.util.Arrays.copyOfRange(all, prev, Math.max(prev + 1, end)));
            out.add(AudioTools.stretch(x, Prefs.speed(c)));
            prev = end;
        }
        return out;
    }

    /** Poetry without a voice: each part stays on screen for a comfortable reading time. */
    private final boolean silentPref() { return Prefs.s(c, Prefs.SILENT, "no").equals("yes"); }

    private static double readSeconds(String hemistich) {
        return Math.max(2.4, Poem.key(hemistich).length() * 0.13);
    }

    private static float[] silence(double sec) { return new float[(int) (sec * AudioTools.SR)]; }

    private float[] clip(Tts.Pcm p) {
        float[] x = AudioTools.trim(AudioTools.toFloat(p));
        AudioTools.normalize(x);
        return x;
    }

    private String[] fontList() {
        try {
            String[] all = c.getAssets().list("fonts");
            List<String> f = new ArrayList<>();
            if (all != null) for (String s : all) if (s.endsWith(".ttf")) f.add(s);
            return f.toArray(new String[0]);
        } catch (Exception e) {
            return new String[0];
        }
    }

    private void status(String s, float p) { l.onStatus(s, p, null); }

    private void checkCancel() throws InterruptedException { if (cancelled) throw new InterruptedException(); }

    private Uri saveToMovies(File src, String name) throws Exception {
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Bayt");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Could not save to Movies.");
        try (InputStream in = new FileInputStream(src); OutputStream o = cr.openOutputStream(uri)) {
            if (o == null) throw new Exception("Could not save to Movies.");
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
        v.clear();
        v.put(MediaStore.Video.Media.IS_PENDING, 0);
        cr.update(uri, v, null, null);
        return uri;
    }

    // ---------------- history (for "already used" and daily-pace checks)

    static JSONArray history(Context c) {
        try { return new JSONArray(Prefs.s(c, Prefs.HISTORY, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void addHistory(Context c, Poem p, Result r) {
        try {
            JSONArray h = history(c);
            JSONObject e = new JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("id", p.id())
                    .put("uri", r.uri.toString())
                    .put("title", r.title)
                    .put("desc", r.description)
                    .put("sec", r.seconds)
                    .put("poet", p.poet)
                    .put("poem", p.toJson());
            h.put(e);
            JSONArray trimmed = new JSONArray();
            for (int i = Math.max(0, h.length() - 500); i < h.length(); i++) trimmed.put(h.get(i));
            Prefs.put(c, Prefs.HISTORY, trimmed.toString());
        } catch (Exception ignored) { }
    }

    static void removeHistory(Context c, long t) {
        JSONArray h = history(c), out = new JSONArray();
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optLong("t") != t) out.put(e);
        }
        Prefs.put(c, Prefs.HISTORY, out.toString());
    }

    /** Most recent time this poem was made, or 0. */
    static long lastMade(Context c, String id) {
        JSONArray h = history(c);
        long last = 0;
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) last = Math.max(last, e.optLong("t"));
        }
        return last;
    }

    /** Different poems made today. */
    static int madeToday(Context c) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long start = cal.getTimeInMillis();
        JSONArray h = history(c);
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && e.optLong("t") >= start) ids.add(e.optString("id"));
        }
        return ids.size();
    }
}
