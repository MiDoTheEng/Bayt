package app.bayt;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hadith videos. The text is NEVER written or changed by AI: it is the fully diacritized text of the
 * collection (hadith-api by fawazahmed0, from sunnah sources). Only hadiths whose every word carries
 * tashkeel are used, so the voice has nothing to guess. Each part is recorded, then Gemini listens to it
 * and compares it with the written tashkeel; a part with a mistake is recorded again (best of 3).
 */
final class Hadith {
    /** {id, Arabic name, English name, highest number, translations that exist} */
    static final String[][] BOOKS = {
        {"nawawi", "الأربعون النووية", "An-Nawawi's Forty Hadith", "42", "eng,tur,fra,ben"},
        {"qudsi", "الأحاديث القدسية", "Forty Hadith Qudsi", "40", "eng,fra"},
        {"bukhari", "صحيح البخاري", "Sahih al-Bukhari", "7563", "eng,urd,ind,tur,fra,ben"},
        {"muslim", "صحيح مسلم", "Sahih Muslim", "7563", "eng,urd,ind,tur,fra,ben"}};

    static final String[][] LANGS = {
        {"eng", "English"}, {"urd", "اردو  Urdu"}, {"ind", "Bahasa Indonesia"},
        {"tur", "Türkçe"}, {"fra", "Français"}, {"ben", "বাংলা  Bangla"}};

    static final int MAX_WORDS = 80;          // fits in a Short (under 59 s) when read calmly
    static final double MAX_SECONDS = 59.0;

    private Hadith() {}

    static String[] book(String id) {
        for (String[] b : BOOKS) if (b[0].equals(id)) return b;
        return BOOKS[0];
    }

    static boolean hasLang(String book, String lang) {
        for (String l : book(book)[4].split(",")) if (l.equals(lang)) return true;
        return false;
    }

    static String langName(String code) {
        for (String[] l : LANGS) if (l[0].equals(code)) return l[1];
        return code;
    }

    // ------------------------------------------------------------------ fetching

    private static String get(Context c, String edition, int n) throws Exception {
        File dir = new File(c.getFilesDir(), "hadith/" + edition);
        dir.mkdirs();
        File f = new File(dir, n + ".json");
        if (f.exists() && f.length() > 20) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        String[] urls = {
            "https://cdn.jsdelivr.net/gh/fawazahmed0/hadith-api@1/editions/" + edition + "/" + n + ".min.json",
            "https://raw.githubusercontent.com/fawazahmed0/hadith-api/1/editions/" + edition + "/" + n + ".min.json"};
        Exception last = null;
        for (String u : urls) {
            try {
                String s = new String(Net.get(u, new HashMap<>()), StandardCharsets.UTF_8);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
                return s;
            } catch (Exception e) { last = e; }
        }
        throw last == null ? new Exception("Couldn't load the hadith.") : last;
    }

    /** The raw text of hadith n in an edition, or "" if that number has no text. */
    private static String raw(Context c, String edition, int n) throws Exception {
        JSONArray hs = new JSONObject(get(c, edition, n)).optJSONArray("hadiths");
        if (hs == null) return "";
        for (int i = 0; i < hs.length(); i++) {
            String t = hs.getJSONObject(i).optString("text", "").trim();
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    // ------------------------------------------------------------------ cleaning (no AI, nothing invented)

    private static final String V = "[\\u064B-\\u0652\\u0670]*";
    private static final String AR = "\\u0621-\\u064A\\u064B-\\u0652\\u0670";

    /** A pattern that matches these letters whatever the order/presence of harakat. */
    private static String p(String... words) {
        StringBuilder b = new StringBuilder();
        for (String w : words) {
            if (b.length() > 0) b.append('|');
            for (int i = 0; i < w.length(); i++) {
                char ch = w.charAt(i);
                if (ch == ' ') b.append("\\s+");
                else b.append(Pattern.quote(String.valueOf(ch))).append(V);
            }
        }
        return b.toString();
    }

    static final String SAW = "صَلَّى اللَّهُ عَلَيْهِ وَسَلَّمَ";
    private static final String[][] FORMULAS = {
        {"صل[ىي]\\s*الله\\s*عل[يى]ه\\s*و\\s*سلم", SAW},
        {"\\uFDFA", SAW},
        {"رض[يى]\\s*الله\\s*عنهما", "رَضِيَ اللَّهُ عَنْهُمَا"},
        {"رض[يى]\\s*الله\\s*عنها", "رَضِيَ اللَّهُ عَنْهَا"},
        {"رض[يى]\\s*الله\\s*عنهم", "رَضِيَ اللَّهُ عَنْهُمْ"},
        {"رض[يى]\\s*الله\\s*عنه", "رَضِيَ اللَّهُ عَنْهُ"},
        {"عز\\s*وجل", "عَزَّ وَجَلَّ"},
        {"(?<![" + AR + "])تعالى(?![" + AR + "])", "تَعَالَى"}};

    private static final Pattern TAIL = Pattern.compile("(?:^|\\s)(?:" + p("رواه", "حديث حسن", "حديث صحيح", "رويناه") + ")(?=\\s|[،.]|$)");
    private static final Pattern PROPH = Pattern.compile("(?:" + p("النبي", "للنبي") + "|" + p("رسول") + "\\s+ا?" + V + "ل" + V + "ل" + V + "ه" + V + ")");
    private static final Pattern INCOMPLETE = Pattern.compile(p("بهذا الإسناد", "بهذا الاسناد", "مثل ذلك", "مثله", "بمثله", "نحوه", "بنحوه", "بمعناه", "مثل حديث", "نحو حديث", "وفي رواية", "قال أبو عبد الله", "قال أبو عيسى"));
    private static final Pattern CHAIN = Pattern.compile(p("حدث", "أخبر", "أنبأ"));
    private static final Pattern AN = Pattern.compile("(?:^|\\s)(ع" + V + "ن" + V + ")\\s+(\\S+)");
    private static final Pattern BY_PRONOUN = Pattern.compile("^(?:" + p("أبيه", "عمه", "جده", "أمه", "أبيها", "خالته", "مولاه", "رجل") + ")[،,]?$");

    /** @return {spoken text, tail (who reported it)} or null if this hadith can't be read perfectly. */
    static String[] clean(String book, String t) {
        t = t.replace("<br>", " ").replace("‏", "").replace("‎", "").replace('ـ', ' ');
        for (String[] f : FORMULAS) t = t.replaceAll(f[0], f[1]);
        if (book.equals("bukhari") || book.equals("muslim")) {
            // drop the chain of narrators: start from the companion ("عن أبي هريرة ...")
            if (INCOMPLETE.matcher(t).find()) return null;
            Matcher m = PROPH.matcher(t);
            if (!m.find()) return null;
            int best = -1;
            Matcher a = AN.matcher(t.substring(0, m.start()));
            while (a.find()) {
                if (PROPH.matcher(t.substring(a.start(2))).lookingAt()) continue;   // "عن النبي" itself
                if (BY_PRONOUN.matcher(a.group(2)).matches()) { best = -2; continue; }
                best = a.start(1);
            }
            if (best < 0) return null;
            String s = t.substring(best);
            if (CHAIN.matcher(s.substring(0, Math.max(0, m.start() - best))).find()) return null;
            t = s;
        } else if (INCOMPLETE.matcher(t).find()) return null;
        String tail = "";
        Matcher tm = TAIL.matcher(t);
        if (tm.find() && tm.start() > 40) { tail = t.substring(tm.start()).trim(); t = t.substring(0, tm.start()); }
        t = t.replaceAll("\\[[^\\]]*\\]", "").replaceAll("\\(\\d+\\)", "").replaceAll("[\"“”«»]", "");
        if (t.contains("{") || t.contains("﴿")) return null;   // has Quran inside: not for an AI voice
        t = t.replaceAll("\\s+([\\u064B-\\u0652])", "$1");   // a stray space before a haraka
        t = t.replaceAll("\\s+([،.:؛!؟,])", "$1").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("[\\s.،,:]+$", "") + ".";
        int words = t.split("\\s+").length;
        if (words < 12 || words > MAX_WORDS) return null;
        if (!unvoweled(t).isEmpty()) return null;   // a word without tashkeel = the voice would have to guess
        return new String[]{t, tail};
    }

    private static final Pattern SAYING = Pattern.compile(Pattern.quote(SAW) + "[،,]?\\s*(?:" + p("قال", "يقول", "فقال") + ")");

    /** The Prophet's own words are quoted (better Shorts than short event reports). */
    static boolean isSaying(String text) { return SAYING.matcher(text).find(); }

    /** Words (3+ letters) that carry no haraka at all. */
    static List<String> unvoweled(String t) {
        List<String> bad = new ArrayList<>();
        for (String w : t.split("\\s+")) {
            String letters = w.replaceAll("[^\\u0621-\\u064A]", "");
            if (letters.length() >= 3 && !w.matches(".*[\\u064B-\\u0652\\u0670].*")) bad.add(w);
        }
        return bad;
    }

    private static final String[][] REPORTERS = {
        {"البخاري", "البخاري"}, {"مسلم", "مسلم"}, {"الترمذي", "الترمذي"}, {"ابو داود", "أبو داود"},
        {"النسايي", "النسائي"}, {"ابن ماجه", "ابن ماجه"}, {"احمد", "أحمد"}, {"مالك", "مالك"},
        {"الدارقطني", "الدارقطني"}, {"البيهقي", "البيهقي"}, {"الطبراني", "الطبراني"}, {"ابن حبان", "ابن حبان"}, {"الحاكم", "الحاكم"}};

    /** "رواه البخاري ومسلم" from the collection's own note (letters only, no guessing). */
    static String reportedBy(String book, int n, String tail) {
        if (book.equals("bukhari")) return "رواه البخاري (" + Quran.digits(n) + ")";
        if (book.equals("muslim")) return "رواه مسلم (" + Quran.digits(n) + ")";
        String k = " " + tail.replaceAll("[\\u064B-\\u0652\\u0670]", "").replaceAll("[إأآ]", "ا").replace('ئ', 'ي') + " ";
        List<String> who = new ArrayList<>();
        for (String[] r : REPORTERS) {
            if (who.size() >= 2) break;
            if (k.matches("(?s).*[\\s(،و]" + r[0] + "[\\s)،.].*")) who.add(r[1]);
        }
        String s = who.isEmpty() ? "" : "رواه " + String.join(" و", who);
        if (k.contains("حسن")) s += (s.isEmpty() ? "" : " · ") + "حديث حسن";
        return s;
    }

    // ------------------------------------------------------------------ translations

    private static String cleanTranslation(String lang, String t) {
        t = t.replace("<br>", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("\\s*\\[[^\\]]{0,60}\\]\\s*$", "");                       // "[Bukhari & Muslim]"
        t = t.replaceAll("\\s*(It was related by|It was narrated by|Related by)[^.]*\\.?\\s*$", "");
        if (lang.equals("urd")) {
            // the Urdu text starts with the whole chain ("ہم سے ... نے بیان کیا"): start at the Prophet ﷺ
            Matcher m = Pattern.compile("(نبی کریم|رسول اللہ|آپ صلی اللہ)").matcher(t);
            if (t.matches("^(ہم|مجھ|ہمیں|مجھے)\\s.*") || t.contains("بیان کیا") || t.contains("بیان کی") || t.contains("خبر دی")) {
                if (!m.find()) return "";
                t = t.substring(m.start());
            }
        }
        t = t.replaceAll("^Narrated ([^:]{2,60}):\\s*", "$1: ");
        return t.trim();
    }

    // ------------------------------------------------------------------ picking

    /** A hadith ready for review: number 0 = the next unused one that can be read perfectly. */
    static Poem pick(Context c, String book, int number, List<String> langs) throws Exception {
        String[] b = book(book);
        int max = Integer.parseInt(b[3]);
        Set<String> used = used(c);
        Random r = new Random();
        String[] got = null;
        int n = number;
        if (number > 0) {
            if (number > max) throw new Exception(b[1] + " has " + max + " hadiths.");
            String t = raw(c, "ara-" + book, number);
            if (t.isEmpty()) throw new Exception("Hadith " + number + " has no text in this collection. Try another number.");
            got = clean(book, t);
            if (got == null) throw new Exception("Hadith " + number + " can't be read perfectly in a Short (too long, has a long chain, "
                    + "a Quran quote, or words without tashkeel). Leave the number empty and Bayt picks one that can.");
        } else {
            // small books: go in order; big books: random tries (each one is a tiny download)
            List<Integer> order = new ArrayList<>();
            if (max <= 50) { for (int i = 1; i <= max; i++) order.add(i); }
            else { for (int i = 0; i < 40; i++) order.add(1 + r.nextInt(max)); }
            for (int i : order) {
                if (used.contains(book + ":" + i)) continue;
                String t;
                try { t = raw(c, "ara-" + book, i); } catch (Exception e) { if (max <= 50) throw e; continue; }
                if (t.isEmpty()) continue;
                String[] x = clean(book, t);
                if (x != null && (max <= 50 || isSaying(x[0]))) { got = x; n = i; break; }
            }
            if (got == null) throw new Exception(max <= 50
                    ? "You've used every hadith of " + b[1] + " that fits a Short. Pick another collection."
                    : "Couldn't find a short hadith this time. Tap again.");
        }

        Poem p = new Poem();
        p.hadith = true;
        p.hBook = book;
        p.hNo = n;
        p.hText = got[0];
        p.hSrc = reportedBy(book, n, got[1]);
        p.poet = b[1];
        p.era = p.hSrc.isEmpty() ? "حديث رقم " + Quran.digits(n) : p.hSrc;
        for (String l : langs) {
            if (!hasLang(book, l)) continue;
            try {
                String tr = cleanTranslation(l, raw(c, l + "-" + book, n));
                if (!tr.isEmpty()) { p.translations.add(l); p.hTr.add(tr); }
            } catch (Exception ignored) { }
        }
        describe(p, b);
        p.checked = true;
        return p;
    }

    private static void describe(Poem p, String[] b) {
        String plain = p.hText.replaceAll("[\\u064B-\\u0652\\u0670]", "");
        // the Prophet's words: what follows "صلى الله عليه وسلم قال:" if there is such a place
        String opening = "";
        Matcher m = Pattern.compile("صلى الله عليه وسلم[،,]?\\s*(?:قال|يقول)?:?\\s*(.+)").matcher(plain);
        if (m.find()) opening = m.group(1);
        if (opening.split("\\s+").length < 3) opening = plain;
        String[] w = opening.trim().split("\\s+");
        StringBuilder q = new StringBuilder();
        for (int i = 0; i < w.length && q.length() < 38; i++) q.append(i > 0 ? " " : "").append(w[i]);
        String quote = q.toString().replaceAll("[،,.:؛]+$", "");
        p.title = (p.hBook.equals("qudsi") ? "حديث قدسي: «" : "حديث شريف: «") + quote + "…»";
        StringBuilder d = new StringBuilder();
        d.append(p.hText).append("\n\n");
        if (!p.hSrc.isEmpty()) d.append(p.hSrc).append(" — ");
        d.append(b[1]).append("، رقم ").append(Quran.digits(p.hNo)).append('\n');
        d.append(b[2]).append(", hadith ").append(p.hNo).append('\n');
        for (int i = 0; i < p.hTr.size(); i++) d.append('\n').append(p.hTr.get(i)).append('\n');
        d.append("\nText: ").append(b[2]).append(" (hadith-api by fawazahmed0). Read by an AI voice.");
        p.description = d.toString().trim();
        p.tags.clear();
        p.tags.add("حديث");
        p.tags.add(p.hBook.equals("qudsi") ? "حديث_قدسي" : "حديث_شريف");
        p.tags.add("السنة_النبوية");
        p.tags.add(b[1].replace(' ', '_'));
        p.tags.add("hadith");
    }

    // ------------------------------------------------------------------ used list

    private static Set<String> used(Context c) {
        Set<String> s = new HashSet<>();
        for (String x : Prefs.s(c, Prefs.H_USED).split(";")) if (!x.isEmpty()) s.add(x);
        return s;
    }

    static void markUsed(Context c, Poem p) {
        String k = p.hBook + ":" + p.hNo;
        String cur = Prefs.s(c, Prefs.H_USED);
        if (!(";" + cur + ";").contains(";" + k + ";")) Prefs.put(c, Prefs.H_USED, cur.isEmpty() ? k : cur + ";" + k);
    }

    // ------------------------------------------------------------------ parts (one recording + one screen each)

    /** Splits at the hadith's own commas and stops into screen-sized parts. "صلى الله عليه وسلم" is never split. */
    static List<String> parts(Context c, String text, int maxLines) {
        String glued = text.replace(SAW, SAW.replace(' ', ' '))
                .replace("رَضِيَ اللَّهُ عَنْهُ", "رَضِيَ اللَّهُ عَنْهُ")
                .replace("رَضِيَ اللَّهُ عَنْهَا", "رَضِيَ اللَّهُ عَنْهَا")
                .replace("رَضِيَ اللَّهُ عَنْهُمَا", "رَضِيَ اللَّهُ عَنْهُمَا");
        String[] clauses = glued.split("(?<=[،,.:؛!؟])\\s+");
        List<String> out = new ArrayList<>();
        String cur = "";
        for (String cl : clauses) {
            String x = cl.trim();
            if (x.isEmpty()) continue;
            String trial = cur.isEmpty() ? x : cur + " " + x;
            if (Renderer.chunk(c, trial, maxLines).size() == 1) { cur = trial; continue; }
            if (!cur.isEmpty()) out.add(cur);
            List<String> pieces = Renderer.chunk(c, x, maxLines);
            for (int i = 0; i < pieces.size() - 1; i++) out.add(pieces.get(i));
            cur = pieces.get(pieces.size() - 1);
        }
        if (!cur.isEmpty()) out.add(cur);
        for (int i = 0; i < out.size(); i++) out.set(i, out.get(i).replace(' ', ' '));
        return out;
    }

    /** Each translation, cut into the same number of parts in proportion to the Arabic letters. */
    static List<List<String>> splitTranslations(Poem p, List<String> parts) {
        int letters = 0;
        for (String s : parts) letters += Math.max(1, Poem.key(s).length());
        List<List<String>> out = new ArrayList<>();
        for (String tr : p.hTr) {
            String[] tw = tr.trim().split("\\s+");
            List<String> split = new ArrayList<>();
            int acc = 0;
            for (String s : parts) {
                int from = (int) Math.round(tw.length * (double) acc / letters);
                acc += Math.max(1, Poem.key(s).length());
                int to = (int) Math.round(tw.length * (double) acc / letters);
                StringBuilder sb = new StringBuilder();
                for (int q = from; q < to && q < tw.length; q++) sb.append(sb.length() > 0 ? " " : "").append(tw[q]);
                split.add(sb.toString());
            }
            out.add(split);
        }
        return out;
    }

    // ------------------------------------------------------------------ recording + pronunciation check

    static final class Take {
        Tts.Pcm pcm;
        List<String> issues;    // null = not checked (no Gemini key / check unavailable); empty = perfect
    }

    interface Progress { void step(String s); }

    static final int TRIES = 3;

    /** Records one part; Gemini listens and compares with the tashkeel; up to 3 takes, the best is kept. */
    static Take record(Context c, String part, boolean fresh, Progress pr) throws Exception {
        File audit = Tts.hadithAuditFile(c, part);
        if (!fresh && !Tts.fresh) {
            Tts.Pcm cached = Tts.hadithCached(c, part);
            if (cached != null) {
                Take t = new Take();
                t.pcm = cached;
                t.issues = readAudit(audit);
                if (t.issues != null && t.issues.isEmpty()) return t;
                if (t.issues != null || !checkOn(c)) return t;   // checked before (best take kept) or checks are off
            }
        }
        Take best = null;
        for (int k = 0; k < TRIES; k++) {
            if (pr != null) pr.step(k == 0 ? "Recording" : "Re-recording (take " + (k + 1) + ")");
            Take t = new Take();
            t.pcm = Tts.hadith(c, part, k > 0 || fresh);
            if (!checkOn(c)) { t.issues = null; best = t; break; }
            if (pr != null) pr.step("Checking the pronunciation");
            try { t.issues = check(c, t.pcm, part); } catch (Exception e) { t.issues = null; best = t; break; }
            if (best == null || best.issues == null || t.issues.size() < best.issues.size()) best = t;
            if (t.issues.isEmpty()) break;
        }
        Tts.keepHadith(c, part, best.pcm);
        writeAudit(audit, best.issues);
        return best;
    }

    static boolean checkOn(Context c) {
        return !Prefs.s(c, Prefs.GEM_KEY).isEmpty() && !Prefs.s(c, Prefs.H_CHECK, "yes").equals("no");
    }

    /** Gemini hears the recording and lists every word not said exactly as written. */
    static List<String> check(Context c, Tts.Pcm pcm, String part) throws Exception {
        String prompt =
            "You are a strict checker of Arabic pronunciation for recordings of Prophetic hadith.\n"
          + "The recording must say EXACTLY this fully diacritized text:\n" + part + "\n\n"
          + "Listen carefully, word by word. Report every word that was NOT said exactly as written: a wrong, missing or "
          + "extra letter or word; a wrong haraka or i'rab ending (e.g. -u said instead of -a or -i); a missing shadda or "
          + "tanween; a wrong or dropped hamza; a long vowel said short or the reverse; dialect pronunciation.\n"
          + "Do NOT report: stopping with sukun on the last word before a pause or at the very end (waqf); the normal "
          + "dropping of hamzat al-wasl inside speech; speed, tone or voice quality.\n"
          + "Return ONLY JSON: {\"ok\": true or false, \"issues\": [{\"word\": \"<the word as written>\", \"heard\": \"<what was said, "
          + "with tashkeel>\"}]}. ok is true only when issues is empty.";
        JSONObject audio = new JSONObject().put("inline_data", new JSONObject()
                .put("mime_type", "audio/wav").put("data", Base64.encodeToString(wav(pcm), Base64.NO_WRAP)));
        JSONObject j = Gem.json(c, prompt, 0.0, false, audio);
        List<String> out = new ArrayList<>();
        JSONArray is = j.optJSONArray("issues");
        if (is != null) for (int i = 0; i < is.length(); i++) {
            JSONObject o = is.optJSONObject(i);
            if (o == null) continue;
            String w = o.optString("word", "").trim(), h = o.optString("heard", "").trim();
            if (w.isEmpty()) continue;
            if (!h.isEmpty() && h.equals(w)) continue;
            out.add(h.isEmpty() ? w : w + "  ←  " + h);
        }
        if (out.isEmpty() && !j.optBoolean("ok", true)) out.add("(a mistake was heard, word not named)");
        return out;
    }

    private static List<String> readAudit(File f) {
        try {
            if (!f.exists()) return null;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            List<String> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
            return out;
        } catch (Exception e) { return null; }
    }

    private static void writeAudit(File f, List<String> issues) {
        try {
            if (issues == null) { f.delete(); return; }
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(new JSONArray(issues).toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    /** 16-bit mono WAV, down to 16 kHz (smaller upload, same words). */
    static byte[] wav(Tts.Pcm p) {
        int rate = 16000;
        int n = (int) ((long) p.s.length * rate / p.rate);
        ByteBuffer bb = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + n * 2).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        bb.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
          .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        bb.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(n * 2);
        for (int i = 0; i < n; i++) {
            double src = (double) i * p.rate / rate;
            int a = (int) src;
            double f = src - a;
            double v = p.s[Math.min(a, p.s.length - 1)] * (1 - f) + p.s[Math.min(a + 1, p.s.length - 1)] * f;
            bb.putShort((short) Math.max(-32768, Math.min(32767, Math.round(v))));
        }
        return bb.array();
    }

    /** All parts one after another with short pauses, for listening before the video is made. */
    static Tts.Pcm join(List<Tts.Pcm> parts) {
        int rate = parts.isEmpty() ? 24000 : parts.get(0).rate;
        int gap = (int) (rate * 0.35);
        int total = 0;
        for (Tts.Pcm p : parts) total += (int) ((long) p.s.length * rate / p.rate) + gap;
        short[] out = new short[Math.max(1, total)];
        int pos = 0;
        for (Tts.Pcm p : parts) {
            int n = (int) ((long) p.s.length * rate / p.rate);
            for (int i = 0; i < n && pos + i < out.length; i++) out[pos + i] = p.s[Math.min(p.s.length - 1, (int) ((long) i * p.rate / rate))];
            pos += n + gap;
        }
        return new Tts.Pcm(out, rate);
    }
}
