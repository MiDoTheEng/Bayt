package app.bayt;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;

/**
 * Quran: Uthmani text (api.alquran.cloud) and Sheikh Al-Minshawi's real Murattal recitation, per ayah
 * (everyayah.com). No AI, no tokens. Everything downloaded is cached on the tablet.
 */
final class Quran {
    static final String RECITER = "الشيخ محمد صدّيق المنشاوي";
    static final String AUDIO_ROOT = "https://everyayah.com/data/";

    // {EveryAyah folder, Arabic name, short name for titles}
    static final String[][] RECITERS = {
        {"Minshawy_Murattal_128kbps", "الشيخ محمد صدّيق المنشاوي", "المنشاوي"},
        {"Abdul_Basit_Murattal_192kbps", "الشيخ عبد الباسط عبد الصمد", "عبد الباسط"},
        {"Husary_128kbps", "الشيخ محمود خليل الحصري", "الحصري"},
        {"Alafasy_128kbps", "الشيخ مشاري راشد العفاسي", "العفاسي"},
        {"Abdurrahmaan_As-Sudais_192kbps", "الشيخ عبد الرحمن السديس", "السديس"},
        {"Saood_ash-Shuraym_128kbps", "الشيخ سعود الشريم", "الشريم"},
        {"MaherAlMuaiqly128kbps", "الشيخ ماهر المعيقلي", "المعيقلي"},
        {"Ghamadi_40kbps", "الشيخ سعد الغامدي", "الغامدي"},
        {"Yasser_Ad-Dussary_128kbps", "الشيخ ياسر الدوسري", "الدوسري"},
        {"Nasser_Alqatami_128kbps", "الشيخ ناصر القطامي", "القطامي"},
        {"Abu_Bakr_Ash-Shaatree_128kbps", "الشيخ أبو بكر الشاطري", "الشاطري"},
        {"Hani_Rifai_192kbps", "الشيخ هاني الرفاعي", "الرفاعي"},
        {"Muhammad_Ayyoub_128kbps", "الشيخ محمد أيوب", "محمد أيوب"},
        {"Hudhaify_128kbps", "الشيخ علي الحذيفي", "الحذيفي"},
        {"Mohammad_al_Tablaway_128kbps", "الشيخ محمد محمود الطبلاوي", "الطبلاوي"},
        {"Muhammad_Jibreel_128kbps", "الشيخ محمد جبريل", "محمد جبريل"},
        {"Ahmed_ibn_Ali_al-Ajamy_128kbps_ketaballah.net", "الشيخ أحمد العجمي", "العجمي"},
        {"Fares_Abbad_64kbps", "الشيخ فارس عباد", "فارس عباد"},
        {"Ali_Jaber_64kbps", "الشيخ علي جابر", "علي جابر"}};

    // {alquran.cloud edition, button label, credit line, hashtags}
    static final String[][] TRANSLATIONS = {
        {"en.sahih", "English", "English translation: Saheeh International", "Quran QuranRecitation QuranTranslation"},
        {"ur.jalandhry", "اردو · Urdu", "اردو ترجمہ: مولانا فتح محمد جالندھری", "قرآن_پاک اردو_ترجمہ QuranUrdu"},
        {"hi.hindi", "हिंदी · Hindi", "हिंदी अनुवाद: सुहेल फ़ारूक़ ख़ान और सैफ़ुर्रहमान नदवी", "क़ुरआन QuranHindi हिंदी_अनुवाद"}};

    static String[] translationInfo(String edition) {
        for (String[] t : TRANSLATIONS) if (t[0].equals(edition)) return t;
        return null;
    }

    /** One ayah's translation (cached). */
    static String translation(Context c, String edition, int s, int a) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/tr/" + edition);
        dir.mkdirs();
        File f = new File(dir, s + "_" + a + ".txt");
        if (f.exists() && f.length() > 0) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        byte[] r = Net.get("https://api.alquran.cloud/v1/ayah/" + s + ":" + a + "/" + edition, new HashMap<>());
        String t = new JSONObject(new String(r, StandardCharsets.UTF_8)).getJSONObject("data").getString("text").trim();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(t.getBytes(StandardCharsets.UTF_8)); }
        return t;
    }

    static int reciterIndex(String folder) {
        for (int i = 0; i < RECITERS.length; i++) if (RECITERS[i][0].equals(folder)) return i;
        return 0;
    }

    static String currentReciter(Context c) { return RECITERS[reciterIndex(Prefs.s(c, Prefs.Q_RECITER, RECITERS[0][0]))][0]; }

    /** Where this reciter stopped last time: {surah, ayah, word, offset in ms}. */
    static int[] position(Context c, String folder) {
        try {
            String[] p = Prefs.s(c, "qpos_" + folder, "").split(",");
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])};
        } catch (Exception e) {
            return null;
        }
    }

    static void savePosition(Context c, String folder, int s, int a, int w, int offMs) {
        Prefs.put(c, "qpos_" + folder, s + "," + a + "," + w + "," + offMs);
    }
    static final String BASMALA = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ";

    static final String[] NAMES = {"الفاتحة", "البقرة", "آل عمران", "النساء", "المائدة", "الأنعام", "الأعراف", "الأنفال",
        "التوبة", "يونس", "هود", "يوسف", "الرعد", "إبراهيم", "الحجر", "النحل", "الإسراء", "الكهف", "مريم", "طه",
        "الأنبياء", "الحج", "المؤمنون", "النور", "الفرقان", "الشعراء", "النمل", "القصص", "العنكبوت", "الروم", "لقمان",
        "السجدة", "الأحزاب", "سبأ", "فاطر", "يس", "الصافات", "ص", "الزمر", "غافر", "فصلت", "الشورى", "الزخرف",
        "الدخان", "الجاثية", "الأحقاف", "محمد", "الفتح", "الحجرات", "ق", "الذاريات", "الطور", "النجم", "القمر",
        "الرحمن", "الواقعة", "الحديد", "المجادلة", "الحشر", "الممتحنة", "الصف", "الجمعة", "المنافقون", "التغابن",
        "الطلاق", "التحريم", "الملك", "القلم", "الحاقة", "المعارج", "نوح", "الجن", "المزمل", "المدثر", "القيامة",
        "الإنسان", "المرسلات", "النبأ", "النازعات", "عبس", "التكوير", "الانفطار", "المطففين", "الانشقاق", "البروج",
        "الطارق", "الأعلى", "الغاشية", "الفجر", "البلد", "الشمس", "الليل", "الضحى", "الشرح", "التين", "العلق",
        "القدر", "البينة", "الزلزلة", "العاديات", "القارعة", "التكاثر", "العصر", "الهمزة", "الفيل", "قريش",
        "الماعون", "الكوثر", "الكافرون", "النصر", "المسد", "الإخلاص", "الفلق", "الناس"};

    static final int[] COUNTS = {7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111, 43, 52, 99, 128, 111, 110, 98,
        135, 112, 78, 118, 64, 77, 227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83, 182, 88, 75, 85, 54, 53, 89, 59, 37, 35,
        38, 29, 18, 45, 60, 49, 62, 55, 78, 96, 29, 22, 24, 13, 14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28, 20, 56,
        40, 31, 50, 40, 46, 42, 29, 19, 36, 25, 22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19, 5, 8, 8, 11, 11, 8, 3, 9,
        5, 4, 7, 3, 6, 3, 5, 4, 5, 6};

    private Quran() {}

    static String surahTitle(int s) { return "سورة " + NAMES[s - 1]; }

    static String digits(int n) {
        String d = String.valueOf(n);
        StringBuilder b = new StringBuilder();
        for (char ch : d.toCharArray()) b.append((char) ('٠' + (ch - '0')));
        return b.toString();
    }

    /** True when the recitation should start with the basmala (ayah 1 of every surah except Al-Fatiha and At-Tawbah). */
    static boolean needsBasmala(int s, int from) { return from == 1 && s != 1 && s != 9; }

    /** Uthmani text of one ayah (without the basmala that the API adds to ayah 1). */
    static String text(Context c, int s, int a) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/text");
        dir.mkdirs();
        File f = new File(dir, s + "_" + a + ".txt");
        if (f.exists() && f.length() > 0) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        byte[] r = Net.get("https://api.alquran.cloud/v1/ayah/" + s + ":" + a + "/quran-uthmani", new HashMap<>());
        String t = new JSONObject(new String(r, StandardCharsets.UTF_8)).getJSONObject("data").getString("text").trim();
        if (a == 1 && s != 1 && t.startsWith("بِسْمِ")) {
            String[] w = t.split("\\s+");
            if (w.length > 4) {
                StringBuilder b = new StringBuilder();
                for (int i = 4; i < w.length; i++) { if (b.length() > 0) b.append(' '); b.append(w[i]); }
                t = b.toString();
            }
        }
        t = t.replace("﻿", "").trim();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(t.getBytes(StandardCharsets.UTF_8)); }
        return t;
    }

    /** Al-Minshawi's recitation of one ayah, decoded to PCM. */
    static Tts.Pcm audio(Context c, int s, int a) throws Exception { return audio(c, RECITERS[0][0], s, a); }

    // ---------------- Quran.com (Quran Foundation) audio — used first when the reciter is available there
    // {EveryAyah folder, name keyword on Quran.com, style}
    private static final String[][] QC = {
        {"Minshawy_Murattal_128kbps", "minshawi", "murattal"}, {"Abdul_Basit_Murattal_192kbps", "abdul", "murattal"},
        {"Husary_128kbps", "husary", "murattal"}, {"Alafasy_128kbps", "alafasy", ""}, {"Abdurrahmaan_As-Sudais_192kbps", "sudais", ""},
        {"Saood_ash-Shuraym_128kbps", "shuraym", ""}, {"Abu_Bakr_Ash-Shaatree_128kbps", "shatri", ""},
        {"Hani_Rifai_192kbps", "rifai", ""}, {"Mohammad_al_Tablaway_128kbps", "tablaw", ""}};

    /** Quran.com recitation id for this reciter, or -1 if Quran.com doesn't have him (cached). */
    static int qcId(Context c, String folder) {
        String saved = Prefs.s(c, "qcid_" + folder, "");
        if (!saved.isEmpty()) try { return Integer.parseInt(saved); } catch (Exception ignored) { }
        String kw = null, style = null;
        for (String[] q : QC) if (q[0].equals(folder)) { kw = q[1]; style = q[2]; }
        if (kw == null) { Prefs.put(c, "qcid_" + folder, "-1"); return -1; }
        try {
            JSONObject j = new JSONObject(new String(Net.get("https://api.quran.com/api/v4/resources/recitations", new HashMap<>()), StandardCharsets.UTF_8));
            org.json.JSONArray list = j.getJSONArray("recitations");
            for (int i = 0; i < list.length(); i++) {
                JSONObject r = list.getJSONObject(i);
                String name = r.optString("reciter_name", "").toLowerCase(), st = r.optString("style", "").toLowerCase();
                if (!name.contains(kw) || name.contains("muallim") || st.contains("muallim")) continue;
                if (!style.isEmpty() && !st.contains(style)) continue;
                if (style.isEmpty() && st.contains("mujawwad")) continue;
                int id = r.getInt("id");
                Prefs.put(c, "qcid_" + folder, String.valueOf(id));
                return id;
            }
            Prefs.put(c, "qcid_" + folder, "-1");
        } catch (Exception ignored) { }   // not cached: we try again next time
        return -1;
    }

    /**
     * How long each ayah of a surah takes with this reciter (seconds, index 0 = ayah 1), from Quran.com's timing data —
     * one small download per surah, kept. [1][0] is 1 when it's this reciter's real timing, 0 when another reciter's
     * timing is used as an estimate.
     */
    static double[][] ayahSeconds(Context c, String folder, int s) throws Exception {
        int id = qcId(c, folder);
        boolean exact = id > 0;
        try { return timings(c, exact ? id : 7, s, exact); }
        catch (Exception e) { if (!exact) throw e; return timings(c, 7, s, false); }
    }

    private static double[][] timings(Context c, int id, int s, boolean exact) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/timing");
        dir.mkdirs();
        File f = new File(dir, id + "_" + s + ".json");
        String body;
        if (f.exists() && f.length() > 20) body = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        else {
            body = new String(Net.get("https://api.qurancdn.com/api/qdc/audio/reciters/" + id + "/audio_files?chapter=" + s + "&segments=true",
                    new HashMap<>()), StandardCharsets.UTF_8);
            // keep only what we need (the segments are big)
            org.json.JSONArray vt = new JSONObject(body).getJSONArray("audio_files").getJSONObject(0).getJSONArray("verse_timings");
            org.json.JSONArray small = new org.json.JSONArray();
            for (int i = 0; i < vt.length(); i++) {
                JSONObject v = vt.getJSONObject(i);
                small.put(new JSONObject().put("k", v.optString("verse_key")).put("d", v.optLong("duration",
                        v.optLong("timestamp_to") - v.optLong("timestamp_from"))));
            }
            body = small.toString();
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        org.json.JSONArray a = new org.json.JSONArray(body);
        double[] d = new double[COUNTS[s - 1]];
        for (int i = 0; i < a.length(); i++) {
            String k = a.getJSONObject(i).optString("k");
            int ay = Integer.parseInt(k.substring(k.indexOf(':') + 1));
            if (ay >= 1 && ay <= d.length) d[ay - 1] = a.getJSONObject(i).optLong("d") / 1000.0;
        }
        return new double[][]{d, {exact ? 1 : 0}};
    }

    /** The ayah's recording from Quran.com (downloaded once). */
    private static File qcFile(Context c, int id, int s, int a) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/qc" + id);
        dir.mkdirs();
        String name = String.format(java.util.Locale.US, "%03d%03d.mp3", s, a);
        File f = new File(dir, name);
        if (f.exists() && f.length() > 1000) return f;
        File idx = new File(dir, "ch" + s + ".json");
        String json;
        if (idx.exists() && idx.length() > 10) json = new String(Files.readAllBytes(idx.toPath()), StandardCharsets.UTF_8);
        else {
            json = new String(Net.get("https://api.quran.com/api/v4/recitations/" + id + "/by_chapter/" + s + "?per_page=300", new HashMap<>()),
                    StandardCharsets.UTF_8);
            try (FileOutputStream o = new FileOutputStream(idx)) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
        }
        org.json.JSONArray files = new JSONObject(json).getJSONArray("audio_files");
        String url = null;
        for (int i = 0; i < files.length(); i++)
            if (files.getJSONObject(i).optString("verse_key").equals(s + ":" + a)) { url = files.getJSONObject(i).optString("url"); break; }
        if (url == null || url.isEmpty()) throw new Exception("no url");
        if (url.startsWith("//")) url = "https:" + url;
        else if (!url.startsWith("http")) url = "https://verses.quran.com/" + url;
        byte[] mp3 = Net.get(url, new HashMap<>());
        File tmp = new File(dir, name + ".part");
        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(mp3); }
        if (!tmp.renameTo(f)) throw new Exception("Could not save the recitation.");
        return f;
    }

    /** Credit line for the description (Quran.com's terms ask to credit Quran Foundation and the reciter). */
    static String credit(Context c, String folder) {
        String r = RECITERS[reciterIndex(folder)][1];
        return qcId(c, folder) > 0 ? "التلاوة: " + r + " — عبر Quran.com (Quran Foundation)" : "التلاوة: " + r;
    }

    static Tts.Pcm audio(Context c, String folder, int s, int a) throws Exception {
        int id = qcId(c, folder);
        if (id > 0) {
            try { return decode(qcFile(c, id, s, a)); } catch (Exception ignored) { }   // fall back to EveryAyah
        }
        File dir = new File(c.getFilesDir(), folder.startsWith("Minshawy") ? "quran/minshawi" : "quran/" + folder);
        dir.mkdirs();
        String name = String.format(java.util.Locale.US, "%03d%03d.mp3", s, a);
        File f = new File(dir, name);
        if (!f.exists() || f.length() < 1000) {
            byte[] mp3 = Net.get(AUDIO_ROOT + folder + "/" + name, new HashMap<>());
            File tmp = new File(dir, name + ".part");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(mp3); }
            if (!tmp.renameTo(f)) throw new Exception("Could not save the recitation.");
        }
        return decode(f);
    }

    static Tts.Pcm decode(File f) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(f.getAbsolutePath());
        int track = -1;
        MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat m = ex.getTrackFormat(i);
            String mime = m.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) { track = i; fmt = m; break; }
        }
        if (track < 0) { ex.release(); throw new Exception("The recitation file has no audio."); }
        ex.selectTrack(track);
        int rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        boolean isFloat = false;
        MediaCodec dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
        dec.configure(fmt, null, null, 0);
        dec.start();
        short[] out = new short[rate * 30];
        int n = 0;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inDone = false;
        int idle = 0;
        try {
            while (true) {
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = dec.getInputBuffer(ii);
                        int size = ex.readSampleData(b, 0);
                        if (size < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(ii, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING))
                        isFloat = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                } else if (oi >= 0) {
                    idle = 0;
                    ByteBuffer ob = dec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ob = ob.slice().order(ByteOrder.LITTLE_ENDIAN);
                        int frames = isFloat ? info.size / (4 * ch) : info.size / (2 * ch);
                        if (n + frames > out.length) out = java.util.Arrays.copyOf(out, Math.max(out.length * 2, n + frames));
                        for (int i = 0; i < frames; i++) {
                            float sum = 0;
                            for (int k = 0; k < ch; k++) {
                                int idx = i * ch + k;
                                sum += isFloat ? ob.getFloat(idx * 4) * 32767f : ob.getShort(idx * 2);
                            }
                            out[n++] = (short) Math.max(-32767, Math.min(32767, sum / ch));
                        }
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (inDone && ++idle > 300) {
                    break;
                }
            }
        } finally {
            dec.stop();
            dec.release();
            ex.release();
        }
        return new Tts.Pcm(java.util.Arrays.copyOf(out, n), rate);
    }

    /** A Poem that carries a Quran selection, so History can make it again. */
    static Poem spec(int s, int from, int to) {
        Poem p = new Poem();
        p.quranSurah = s;
        p.quranFrom = from;
        p.quranTo = to;
        p.reciter = RECITERS[0][0];
        describe(p, s, from, s, to, false);
        p.checked = true;
        return p;
    }

    /** Title, header and description for a range that may cross into the next surah or end mid-ayah. */
    static void describe(Poem p, int s0, int a0, int s1, int a1, boolean partialEnd) {
        String[] r = RECITERS[reciterIndex(p.reciter)];
        p.poet = surahTitle(s0);
        p.era = "تلاوة " + r[1];
        String range;
        if (s0 == s1) range = a0 == a1 ? "الآية " + digits(a0) : "الآيات " + digits(a0) + "–" + digits(a1);
        else range = "من الآية " + digits(a0) + " إلى " + surahTitle(s1) + " " + digits(a1);
        if (partialEnd) range += " (جزء)";
        p.title = surahTitle(s0) + " | " + range + " | " + r[2];
        if (p.fullSurah) { range = "كاملة"; p.title = surahTitle(s0) + " كاملة | " + r[2]; }
        p.description = "تلاوة خاشعة لفضيلة " + r[1] + " (مرتّل)\n" + surahTitle(s0) + "، " + range;
        p.tags.clear();
        p.tags.add("قرآن_كريم");
        p.tags.add(r[2].replace(' ', '_'));
        p.tags.add(surahTitle(s0).replace(' ', '_'));
        p.tags.add("تلاوة");
        // translations: say so in the title, credit them, and add hashtags people search in those languages
        StringBuilder langs = new StringBuilder();
        for (String e : p.translations) {
            String[] t = translationInfo(e);
            if (t == null) continue;
            if (langs.length() > 0) langs.append(" · ");
            langs.append(e.startsWith("en") ? "English" : e.startsWith("ur") ? "اردو" : "हिंदी");
            p.description += "\n" + t[2];
            for (String h : t[3].split(" ")) if (p.tags.size() < 12) p.tags.add(h);
        }
        if (langs.length() > 0 && p.title.length() < 80) p.title += " | " + langs;
    }
}
