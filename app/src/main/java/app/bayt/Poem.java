package app.bayt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A poem: its verses plus everything the checker adds (tashkeel, poet, meaning, captions, safety). */
final class Poem {
    static final class Verse {
        String a, b;   // first and second hemistich (b may be empty)
        List<String> tr = new ArrayList<>();   // Quran: translations shown under the ayah (rendering only)
        Verse(String a, String b) { this.a = a == null ? "" : a.trim(); this.b = b == null ? "" : b.trim(); }
    }

    List<Verse> verses = new ArrayList<>();
    String poet = "", era = "", hook = "", meaning = "", title = "", description = "";
    List<String> tags = new ArrayList<>();
    Integer deathYear;          // null = unknown
    boolean adSafe = true;
    String adIssue = "";
    int tashkeelKept = 0;       // hemistichs where the AI changed a word, so we kept the original
    boolean checked = false;
    int verified = -1;          // -1 pasted by you, 1 wording found on Wikisource/Wikipedia, 0 not found
    int quranSurah = 0, quranFrom = 0, quranTo = 0;   // set for Quran videos
    String reciter = "";                 // EveryAyah folder
    boolean fullSurah = false;
    int rangeTo = 0;                     // an exact range from..rangeTo (no 59-second limit); 0 = up to 59 s           // a long video of the whole surah (not a Short)
    int startWord = 0, startOffsetMs = 0;          // continue inside a long ayah
    String pieces = "";
    List<String> translations = new ArrayList<>();   // Quran: translation editions shown under the ayat                  // exact pieces used (JSON), so History can remake the same video

    boolean isQuran() { return quranSurah > 0; }

    // Hadith videos: exact diacritized text from the collection (never AI), read by the AI voice
    long bgSeed = 0;
    boolean quote = false;                     // Arabic quote video: just the quote over a photo
    String qText = "", qPerson = "", qInfo = "";
    java.util.List<ImageFinder.Cand> qCands = new ArrayList<>();   // photos found for the quote
    int qPick = -1;                                                // chosen photo, -1 = drawn background                           // poetry: seed of the drawn scene (to keep it)
    boolean hadith = false;
    String hBook = "", hText = "", hSrc = "";
    int hNo = 0;
    List<String> hTr = new ArrayList<>();      // translation texts, same order as translations (language codes)
    String hIssues = "";                       // pronunciation doubts left after the best take
    String sourceText = "";                    // stories: the article text
    List<String> spoken = new ArrayList<>(); // spoken parts, while rendering

    // Strange-but-true stories
    boolean story = false;
    String lang = "en";
    String sourceTitle = "", sourceUrl = "";
    List<String> imageQueries = new ArrayList<>();

    // separators people use between the two halves of a verse
    private static final Pattern SEP = Pattern.compile(
            "\\s*(?:\\*{1,5}|…+|\\.{3,}|\\t+|\\s{3,}|\\s[-–—|]+\\s|\\s?[-–—]{2,}\\s?)\\s*");

    static List<Verse> parse(String raw) {
        List<Verse> out = new ArrayList<>();
        if (raw == null) return out;
        String pending = null;
        for (String line : raw.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            String low = t.toLowerCase();
            if (low.contains("http") || low.contains("www.") || low.contains(".com")) continue;
            t = t.replaceFirst("^[\\d٠-٩]+\\s*[.\\-)\\u066B]\\s*", "");   // "1." or "١-" numbering
            if (!hasArabic(t)) continue;
            String[] parts = SEP.split(t);
            List<String> ps = new ArrayList<>();
            for (String p : parts) if (!p.trim().isEmpty()) ps.add(p.trim());
            if (ps.size() >= 2) {
                if (pending != null) { out.add(new Verse(pending, "")); pending = null; }
                StringBuilder rest = new StringBuilder();
                for (int i = 1; i < ps.size(); i++) { if (i > 1) rest.append(' '); rest.append(ps.get(i)); }
                out.add(new Verse(ps.get(0), rest.toString()));
            } else if (ps.size() == 1) {
                if (pending == null) pending = ps.get(0);
                else { out.add(new Verse(pending, ps.get(0))); pending = null; }
            }
        }
        if (pending != null) out.add(new Verse(pending, ""));
        // a short last line on its own is usually the poet's name, not a verse
        if (out.size() > 1) {
            Verse last = out.get(out.size() - 1);
            if (last.b.isEmpty() && last.a.split("\\s+").length <= 3) out.remove(out.size() - 1);
        }
        return out;
    }

    static boolean hasArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x0621 && ch <= 0x064A) return true;
        }
        return false;
    }

    /** Letters only: no harakat, unified hamza/alef forms. Used to prove the AI kept every word. */
    static String key(String s) {
        if (s == null) return "";
        s = s.replaceAll("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]", "");
        s = s.replaceAll("[إأآٱ]", "ا").replace('ى', 'ي').replace('ة', 'ه')
             .replace('ؤ', 'و').replace('ئ', 'ي').replace("ء", "");
        s = s.replaceAll("[^\\p{L}\\p{N}]", "");
        return s;
    }

    String textKey() {
        StringBuilder b = new StringBuilder();
        for (Verse v : verses) b.append(key(v.a)).append(key(v.b));
        return b.toString();
    }

    String id() {
        if (story) return "s" + Util.sha1(sourceTitle).substring(0, 12);
        if (hadith) return "h" + hBook + "_" + hNo;
        if (quote) return "qt" + Util.sha1(qPerson + qText).substring(0, 12);
        if (isQuran()) return "q" + quranSurah + "_" + quranFrom + "_" + quranTo;
        return Util.sha1(textKey()).substring(0, 16);
    }

    int wordCount(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        return s.trim().split("\\s+").length;
    }

    String hashtagLine() {
        StringBuilder b = new StringBuilder();
        for (String t : tags) {
            String x = t.trim().replace("#", "").replaceAll("\\s+", "_");
            if (x.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append('#').append(x);
        }
        return b.toString();
    }

    org.json.JSONObject toJson() {
        try {
            org.json.JSONObject j = new org.json.JSONObject();
            org.json.JSONArray vs = new org.json.JSONArray();
            for (Verse v : verses) vs.put(new org.json.JSONArray().put(v.a).put(v.b));
            j.put("verses", vs).put("poet", poet).put("era", era).put("meaning", meaning)
             .put("title", title).put("description", description)
             .put("tags", new org.json.JSONArray(tags)).put("adSafe", adSafe).put("adIssue", adIssue);
            if (deathYear != null) j.put("deathYear", deathYear.intValue());
            j.put("verified", verified);
            if (quranSurah > 0) j.put("qs", quranSurah).put("qf", quranFrom).put("qt", quranTo)
                    .put("rc", reciter).put("qw", startWord).put("qo", startOffsetMs).put("qp", pieces)
                    .put("qtr", new org.json.JSONArray(translations)).put("qfull", fullSurah).put("qrange", rangeTo);
            if (story) j.put("sty", true).put("lang", lang).put("srcTitle", sourceTitle).put("srcUrl", sourceUrl)
                        .put("srcText", sourceText).put("imgQ", new org.json.JSONArray(imageQueries));
            if (bgSeed != 0) j.put("bgs", String.valueOf(bgSeed));
            if (quote) {
                org.json.JSONArray qc = new org.json.JSONArray();
                for (ImageFinder.Cand cd : qCands) qc.put(cd.json());
                j.put("qt", true).put("qtx", qText).put("qtp", qPerson).put("qti", qInfo).put("lang", lang).put("qc", qc).put("qpick", qPick);
            }
            if (hadith) j.put("hd", true).put("hb", hBook).put("hn", hNo).put("ht", hText).put("hs", hSrc)
                         .put("qtr", new org.json.JSONArray(translations)).put("htr", new org.json.JSONArray(hTr));
            return j;
        } catch (Exception e) {
            return new org.json.JSONObject();
        }
    }

    static Poem fromJson(org.json.JSONObject j) {
        Poem p = new Poem();
        org.json.JSONArray vs = j.optJSONArray("verses");
        if (vs != null) for (int i = 0; i < vs.length(); i++) {
            org.json.JSONArray v = vs.optJSONArray(i);
            if (v != null) p.verses.add(new Verse(v.optString(0, ""), v.optString(1, "")));
        }
        p.poet = j.optString("poet", "");
        p.era = j.optString("era", "");
        p.meaning = j.optString("meaning", "");
        p.title = j.optString("title", "");
        p.description = j.optString("description", "");
        org.json.JSONArray t = j.optJSONArray("tags");
        if (t != null) for (int i = 0; i < t.length(); i++) p.tags.add(t.optString(i));
        p.adSafe = j.optBoolean("adSafe", true);
        p.adIssue = j.optString("adIssue", "");
        if (j.has("deathYear")) p.deathYear = j.optInt("deathYear");
        p.verified = j.optInt("verified", -1);
        p.quranSurah = j.optInt("qs", 0);
        p.quranFrom = j.optInt("qf", 0);
        p.quranTo = j.optInt("qt", 0);
        p.reciter = j.optString("rc", "");
        p.fullSurah = j.optBoolean("qfull", false);
        p.rangeTo = j.optInt("qrange", 0);
        p.startWord = j.optInt("qw", 0);
        p.startOffsetMs = j.optInt("qo", 0);
        p.pieces = j.optString("qp", "");
        org.json.JSONArray qtr = j.optJSONArray("qtr");
        if (qtr != null) for (int i = 0; i < qtr.length(); i++) p.translations.add(qtr.optString(i));
        try { p.bgSeed = Long.parseLong(j.optString("bgs", "0")); } catch (Exception e) { p.bgSeed = 0; }
        p.quote = j.optBoolean("qt", false);
        p.qText = j.optString("qtx", "");
        p.qPerson = j.optString("qtp", "");
        p.qInfo = j.optString("qti", "");
        if (p.quote) p.lang = j.optString("lang", "ar");
        org.json.JSONArray qc = j.optJSONArray("qc");
        if (qc != null) for (int i = 0; i < qc.length(); i++) p.qCands.add(ImageFinder.Cand.of(qc.optJSONObject(i)));
        p.qPick = Math.min(j.optInt("qpick", -1), p.qCands.size() - 1);
        p.hadith = j.optBoolean("hd", false);
        p.hBook = j.optString("hb", "");
        p.hNo = j.optInt("hn", 0);
        p.hText = j.optString("ht", "");
        p.hSrc = j.optString("hs", "");
        org.json.JSONArray htr = j.optJSONArray("htr");
        if (htr != null) for (int i = 0; i < htr.length(); i++) p.hTr.add(htr.optString(i));
        p.story = j.optBoolean("sty", false);
        p.lang = j.optString("lang", "en");
        p.sourceTitle = j.optString("srcTitle", "");
        p.sourceUrl = j.optString("srcUrl", "");
        org.json.JSONArray iq = j.optJSONArray("imgQ");
        if (iq != null) for (int i = 0; i < iq.length(); i++) p.imageQueries.add(iq.optString(i));
        p.sourceText = j.optString("srcText", "");
        p.checked = true;
        return p;
    }

    String fullDescription() {
        String d = description.trim();
        String h = hashtagLine();
        return h.isEmpty() ? d : d + "\n\n" + h;
    }
}
