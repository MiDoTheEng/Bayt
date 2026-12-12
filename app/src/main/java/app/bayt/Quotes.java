package app.bayt;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Arabic quotes ("مقولات") by famous Arabs of every era — real sayings, checked with Google Search for who really said
 * them. The video is just the quote over a calm photo: no voice.
 */
final class Quotes {
    static final class Cand {
        String quote = "", person = "", era = "", source = "";
        String portraitQ = "", eraQ = "", themeQ = "";   // English search words for the photos (as in Reel)
    }

    private Quotes() {}

    /** Exactly 3 quotes (fast, little quota): by different people, none used before. topic may be empty, a theme or a person. */
    static List<Cand> find(Context c, String topic) throws Exception {
        String used = Prefs.s(c, Prefs.QT_USED, "");
        StringBuilder pr = new StringBuilder();
        pr.append("You help the creator of a YouTube Shorts channel of Arabic quotes (مقولات). ");
        if (topic == null || topic.trim().isEmpty())
            pr.append("Choose exactly 3 beautiful, well-known Arabic quotes by 3 DIFFERENT famous Arabs, from different eras ")
              .append("(pre-Islamic, the companions and early Islam, Umayyad, Abbasid, al-Andalus, later centuries, and modern times: ")
              .append("poets, scholars, philosophers, writers, thinkers — e.g. the like of علي بن أبي طالب، عمر بن الخطاب، الحسن البصري، ")
              .append("الشافعي، الجاحظ، المتنبي، أبو العلاء المعري، ابن سينا، ابن رشد، ابن خلدون، ابن القيم، جبران خليل جبران، ")
              .append("مصطفى صادق الرافعي، طه حسين، عباس العقاد، نجيب محفوظ، مصطفى محمود، محمود درويش — and many others). ")
              .append("Vary the themes (wisdom, life, patience, love, friendship, knowledge, time, hope...).\n");
        else
            pr.append("Find exactly 3 beautiful Arabic quotes about or by: ").append(topic.trim())
              .append(". If it is a person, all 3 are by that person; otherwise by 3 different famous Arabs from different eras.\n");
        pr.append("Rules: every quote was really said or written by that person, originally in Arabic — check with Google Search and ")
          .append("prefer quotes with a known source (a book, a diwan, a letter, a speech). Skip sayings commonly misattributed online. ")
          .append("Do NOT use Quran verses or hadith of the Prophet ﷺ. Keep the quote's exact well-known wording, 5 to 30 words; ")
          .append("for a poem, at most one verse (two halves separated by ' … '). ")
          .append("No hate, mockery of groups, sexual content, violence, or political / sectarian disputes (advertisers limit ads there).\n");
        if (!used.isEmpty()) pr.append("Do not repeat any of these quotes:\n").append(used).append('\n');
        pr.append("Return ONLY one JSON object: {\"quotes\":[{\"quote\":\"...\",\"person\":\"the name as Arabs know it\",")
          .append("\"era\":\"their era or lifetime in Arabic, e.g. العصر العباسي or ١٨٨٣–١٩٣١\",")
          .append("\"source\":\"where it comes from in Arabic, e.g. من ديوانه / من كتاب النبي، or empty if unknown\",")
          .append("\"died\": the year the person died (0 if alive),")
          .append("\"portrait_query\": the person's name in English if they died before 1960 (their photo is then public domain), otherwise \"\",")
          .append("\"era_query\": 3 to 5 English words describing an old painting, miniature, manuscript illustration or engraving of a man ")
          .append("(or woman, if the speaker was a woman) from the speaker's era and culture, e.g. \"medieval Arabic scholar miniature\", ")
          .append("\"Arab poet manuscript illustration\", \"19th century Arab portrait painting\"; for a modern speaker use \"\",")
          .append("\"theme_query\": 2 to 4 English words describing a calm, beautiful photograph that matches the quote's mood ")
          .append("(landscape, sky, sea, road, light, desert), never people}]}");
        JSONObject j;
        try { j = Gem.jsonSearched(c, pr.toString(), 0.7); }
        catch (Exception e) { j = Gem.json(c, pr.toString(), 0.7, false); }   // search not available: plain answer
        JSONArray a = j.optJSONArray("quotes");
        List<Cand> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length() && out.size() < 3; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Cand q = new Cand();
            q.quote = o.optString("quote", "").trim().replaceAll("^[\"«“]+|[\"»”]+$", "").trim();
            q.person = o.optString("person", "").trim();
            q.era = o.optString("era", "").trim();
            q.source = o.optString("source", "").trim();
            int died = o.optInt("died", 0);
            q.portraitQ = died > 0 && died < 1960 ? o.optString("portrait_query", "").trim() : "";
            q.eraQ = o.optString("era_query", "").trim();
            q.themeQ = o.optString("theme_query", "").trim();
            if (q.themeQ.isEmpty()) q.themeQ = "calm desert sunset";
            if (q.quote.isEmpty() || q.person.isEmpty()) continue;
            out.add(q);
        }
        if (out.isEmpty()) throw new Exception("Gemini returned no quotes. Try again.");
        return out;
    }

    /** The video's data: the quote, who said it, title/description/hashtags. */
    static Poem toPoem(Cand q) {
        Poem p = new Poem();
        p.quote = true;
        p.lang = "ar";
        p.qText = q.quote;
        p.qPerson = q.person;
        p.qInfo = q.era + (q.era.isEmpty() || q.source.isEmpty() ? "" : "  ·  ") + q.source;
        String plain = q.quote.replaceAll("[\\u064B-\\u0652\\u0670]", "");
        String[] w = plain.split("\\s+");
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < w.length && t.length() < 45; i++) t.append(i > 0 ? " " : "").append(w[i]);
        p.title = "«" + t + (t.length() < plain.length() ? "…" : "") + "» — " + q.person;
        p.description = "«" + q.quote + "»\n— " + q.person + (p.qInfo.isEmpty() ? "" : "\n" + p.qInfo);
        p.tags.add("مقولات");
        p.tags.add("حكم");
        p.tags.add(q.person.replace(' ', '_'));
        p.tags.add("اقتباسات");
        p.tags.add("quotes");
        p.checked = true;
        return p;
    }

    static void markUsed(Context c, Poem p) {
        String cur = Prefs.s(c, Prefs.QT_USED, "");
        String line = p.qPerson + ": " + p.qText;
        String next = cur.isEmpty() ? line : cur + "\n" + line;
        String[] lines = next.split("\n");
        if (lines.length > 40) next = String.join("\n", java.util.Arrays.copyOfRange(lines, lines.length - 40, lines.length));
        Prefs.put(c, Prefs.QT_USED, next);
    }
}
