package app.bayt;

import android.content.Context;
import android.content.SharedPreferences;

/** All settings live here. Defaults are chosen for the best Arabic recitation we know of. */
final class Prefs {
    static final String ENGINE = "engine";              // "gemini" or "azure"
    static final String GEM_KEY = "gemKey";
    static final String GEM_TTS_MODEL = "gemTtsModel";
    static final String GEM_VOICE = "gemVoice";
    static final String GEM_POETRY_STYLE = "gemPoetryStyle";
    static final String GEM_NARRATION_STYLE = "gemNarrationStyle";
    static final String GEM_TEXT_MODEL = "gemTextModel";
    static final String AZ_KEY = "azKey";
    static final String AZ_REGION = "azRegion";
    static final String AZ_VOICE = "azVoice";
    static final String HANDLE = "handle";
    static final String Q_HANDLE = "qHandle";
    static final String T_HANDLE = "tHandle";
    static final String QT_USED = "qtUsed";
    static final String QT_TOPIC = "qtTopic";             // recent Arabic quotes already made (so none repeats)
    static final String S_HANDLE = "sHandle";             // handle shown on story videos
    static final String S_LANG = "sLang";                 // "en" or "ar"
    static final String S_REMIND = "sRemind";             // "yes" = daily reminder
    static final String S_HOUR = "sHour";
    static final String STORY_USED = "storyUsed";
    static final String STORY_STYLE_EN = "Engaging documentary storyteller in clear English: curious, warm, with suspense and natural pauses; brisk pace.";
    static final String STORY_STYLE_AR = "Engaging documentary storyteller in clear Modern Standard Arabic: curious, warm, with suspense and natural pauses; brisk pace. Pronounce every haraka as written.";             // handle shown on tafsir videos
    static final String H_HANDLE = "hHandle";             // handle shown on hadith videos
    static final String H_BOOK = "hBook";                 // hadith collection
    static final String H_TR = "hTr";                     // hadith translation languages, comma separated
    static final String H_USED = "hUsed";                 // "book:number;..." already made
    static final String H_CHECK = "hCheck";               // "no" = don't let Gemini check the pronunciation
    static final String HADITH_STYLE =
        "Reverent, calm and very clear reader of Prophetic hadith in classical Arabic (fusha), like a scholar teaching in a mosque. "
      + "Read EXACTLY the diacritized text, word for word: pronounce every haraka, shadda, tanween, sukun and hamza as written, "
      + "with the full i'rab endings; correct makharij for ع ح ق ط ض ظ ص ث ذ; no dialect; add, skip or change nothing. "
      + "Steady, unhurried pace; a short pause at each comma; stop with sukun only at the very end.";
    static final String T_SOURCE = "tSource";
    static final String T_REC = "tRec";             // handle shown on Quran videos (separate channel)
    static final String PEXELS_KEY = "pexelsKey";
    static final String NATURE_RECENT = "natureRecent";
    static final String Q_BG = "qBg";                     // "nature" or "classic"
    static final String MODE = "mode";
    static final String P_USED = "pUsed";                 // Wikisource poems already used
    static final String P_BG = "pBg";                   // poetry background: "scene" (drawn poet scene) or "mix" (classic styles)
    static final String P_BG_LOCK = "pBgLock";          // seed of a scene the user kept ("" = a new scene every time)
    static final String P_THEME = "pTheme", P_ERA = "pEra", P_POET = "pPoet", P_COUNT = "pCount";                    // "poetry" or "quran"
    static final String Q_SURAH = "qSurah", Q_FROM = "qFrom", Q_TO = "qTo";
    static final String Q_RECITER = "qReciter";
    static final String Q_TR = "qTr";                     // translation editions, comma separated
    static final String AMBIENCE = "ambience";          // "none", "wind", "drone"
    static final String DRAFT = "draft";
    static final String DRAFT_POET = "draftPoet";
    static final String HISTORY = "history";            // JSON array of made videos
    static final String RECIPES = "recipes";            // recent look signatures, to never repeat a look

    static final String DEF_GEM_TTS_MODEL = "gemini-3.8-flash-tts";
    static final String DEF_GEM_TEXT_MODEL = "gemini-flash-latest";
    static final String DEF_GEM_VOICE = "Charon";
    static final String DEF_POETRY_STYLE =
            "Classical Arabic poetry recitation in eloquent Fusha (إلقاء شعري فصيح). "
          + "A deep, warm, dignified voice; expressive, with a natural flowing pace (not slow, not rushed), like a master reciter. "
          + "Pronounce every haraka exactly as written, respect the meter, "
          + "and pause naturally between the two halves of the verse.";
    /** The first version's style asked for a slow reading; users who kept it get the new default. */
    static final String OLD_POETRY_STYLE =
            "Classical Arabic poetry recitation in eloquent Fusha (إلقاء شعري فصيح). "
          + "A deep, warm, dignified voice; slow and expressive, like a master reciter. "
          + "Pronounce every haraka exactly as written, respect the meter, "
          + "and pause naturally between the two halves of the verse.";
    static final String SPEED = "speed";
    static final String SILENT = "silent";              // "yes" = poetry videos without a voice (text + background sound)                // recitation speed, e.g. "1.15"
    static final String ONE_TAKE = "oneTake";           // "no" = poetry recorded verse by verse (default: the whole poem in one take)

    static final String DEF_NARRATION_STYLE =
            "Calm, clear Modern Standard Arabic narration; warm and engaging, moderate pace. "
          + "Pronounce every haraka exactly as written.";
    static final String DEF_AZ_REGION = "uaenorth";
    static final String DEF_AZ_VOICE = "ar-SA-HamedNeural";

    static final String[] GEMINI_VOICES = {
            "Charon", "Algenib", "Orus", "Iapetus", "Alnilam", "Rasalgethi", "Enceladus", "Fenrir",
            "Schedar", "Sadaltager", "Umbriel", "Zubenelgenubi", "Achird", "Algieba", "Gacrux",
            "Puck", "Kore", "Zephyr", "Leda", "Aoede", "Callirrhoe", "Autonoe", "Despina",
            "Erinome", "Laomedeia", "Achernar", "Pulcherrima", "Sadachbia", "Vindemiatrix", "Sulafat"};

    static final String[] AZURE_VOICES = {
            "ar-SA-HamedNeural", "ar-SA-ZariyahNeural", "ar-EG-ShakirNeural", "ar-EG-SalmaNeural",
            "ar-AE-HamdanNeural", "ar-AE-FatimaNeural", "ar-JO-TaimNeural", "ar-JO-SanaNeural",
            "ar-SY-LaithNeural", "ar-SY-AmanyNeural"};

    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("bayt", Context.MODE_PRIVATE); }

    static String s(Context c, String k, String def) {
        String v = p(c).getString(k, null);
        return v == null || v.trim().isEmpty() ? def : v;
    }

    static String s(Context c, String k) {
        switch (k) {
            case ENGINE: return s(c, k, "gemini");
            case GEM_TTS_MODEL: return s(c, k, DEF_GEM_TTS_MODEL);
            case GEM_TEXT_MODEL: return s(c, k, DEF_GEM_TEXT_MODEL);
            case GEM_VOICE: return s(c, k, DEF_GEM_VOICE);
            case GEM_POETRY_STYLE: {
                String v = s(c, k, DEF_POETRY_STYLE);
                return v.equals(OLD_POETRY_STYLE) ? DEF_POETRY_STYLE : v;
            }
            case SPEED: return s(c, k, "1.15");
            case GEM_NARRATION_STYLE: return s(c, k, DEF_NARRATION_STYLE);
            case AZ_REGION: return s(c, k, DEF_AZ_REGION);
            case AZ_VOICE: return s(c, k, DEF_AZ_VOICE);
            case AMBIENCE: return s(c, k, "drone");
            default: return s(c, k, "");
        }
    }

    static float speed(Context c) {
        try { return Math.max(0.8f, Math.min(1.5f, Float.parseFloat(s(c, SPEED)))); } catch (Exception e) { return 1.15f; }
    }

    static void put(Context c, String k, String v) { p(c).edit().putString(k, v == null ? "" : v.trim()).apply(); }
}
