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
    static final String AUDIO_BASE = "https://everyayah.com/data/Minshawy_Murattal_128kbps/";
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
    static Tts.Pcm audio(Context c, int s, int a) throws Exception {
        File dir = new File(c.getFilesDir(), "quran/minshawi");
        dir.mkdirs();
        String name = String.format(java.util.Locale.US, "%03d%03d.mp3", s, a);
        File f = new File(dir, name);
        if (!f.exists() || f.length() < 1000) {
            byte[] mp3 = Net.get(AUDIO_BASE + name, new HashMap<>());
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
        p.poet = surahTitle(s);
        p.era = "تلاوة " + RECITER;
        String range = from == to ? "الآية " + digits(from) : "الآيات " + digits(from) + "–" + digits(to);
        p.title = surahTitle(s) + " | " + range + " | المنشاوي";
        p.description = "تلاوة خاشعة لفضيلة " + RECITER + " (مرتّل)\n" + surahTitle(s) + "، " + range;
        p.tags.add("قرآن_كريم");
        p.tags.add("المنشاوي");
        p.tags.add(surahTitle(s).replace(' ', '_'));
        p.tags.add("تلاوة");
        p.checked = true;
        return p;
    }
}
