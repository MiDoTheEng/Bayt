package app.bayt;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns Arabic text into speech (Gemini or Azure). Results are cached, so a new look never pays twice. */
final class Tts {
    static final class Pcm {
        short[] s;
        int rate;
        Pcm(short[] s, int rate) { this.s = s; this.rate = rate; }
    }

    static final String LITE_TTS = "gemini-3.8-flash-lite-tts";

    private Tts() {}

    /** @param poetry true for verses (recitation style), false for intro/meaning (narration style) */
    static final String HEMI = "\u2016", VERSE = "\u2042";

    /** When true, the next recordings ignore the saved ones (a "new take"). Set by the generator for one run. */
    static volatile boolean fresh = false;   // break markers inside one recording

    /** The whole poem in ONE recording, so every verse is read in the same voice, tone and pace. */
    static Pcm speakPoem(Context c, java.util.List<Poem.Verse> verses) throws Exception {
        StringBuilder t = new StringBuilder();
        for (Poem.Verse v : verses) {
            if (t.length() > 0) t.append(' ').append(VERSE).append(' ');
            t.append(v.a);
            if (!v.b.isEmpty()) t.append(' ').append(HEMI).append(' ').append(v.b);
        }
        return speak(c, t.toString(), "", true);
    }

    static Pcm speak(Context c, String a, String b, boolean poetry) throws Exception {
        return speak(c, a, b, poetry, Prefs.s(c, poetry ? Prefs.GEM_POETRY_STYLE : Prefs.GEM_NARRATION_STYLE), "ar");
    }

    /** Story narration in English or Arabic. */
    static Pcm story(Context c, String text, String lang) throws Exception {
        return speak(c, text, "", false, lang.equals("ar") ? Prefs.STORY_STYLE_AR : Prefs.STORY_STYLE_EN, lang);
    }

    private static File cacheFile(Context c, String a, String b, boolean poetry, String style, String lang) {
        String engine = Prefs.s(c, Prefs.ENGINE);
        String id = engine + "|" + (engine.equals("azure")
                ? azVoice(c, lang)
                : Prefs.s(c, Prefs.GEM_TTS_MODEL) + "|" + Prefs.s(c, Prefs.GEM_VOICE) + "|" + style)
                + "|" + poetry + "|" + lang + "|" + a + "|" + b;
        // hadith takes are kept with the app's files (chosen after checking), the rest is a plain cache
        File dir = style.equals(Prefs.HADITH_STYLE) ? new File(c.getFilesDir(), "tts-hadith") : new File(c.getCacheDir(), "tts");
        dir.mkdirs();
        return new File(dir, Util.sha1(id) + ".pcm");
    }

    // ---------------- Hadith: careful reading of the written tashkeel; takes are checked and the best is kept

    static Pcm hadith(Context c, String text, boolean force) throws Exception {
        return speak(c, text, "", false, Prefs.HADITH_STYLE, "ar", force);
    }

    static Pcm hadithCached(Context c, String text) {
        File f = cacheFile(c, text, "", false, Prefs.HADITH_STYLE, "ar");
        try { return f.exists() && f.length() > 8 ? read(f) : null; } catch (Exception e) { return null; }
    }

    static void keepHadith(Context c, String text, Pcm p) {
        write(cacheFile(c, text, "", false, Prefs.HADITH_STYLE, "ar"), p);
    }

    static File hadithAuditFile(Context c, String text) {
        File f = cacheFile(c, text, "", false, Prefs.HADITH_STYLE, "ar");
        return new File(f.getParentFile(), f.getName().replace(".pcm", ".check"));
    }

    private static Pcm speak(Context c, String a, String b, boolean poetry, String style, String lang) throws Exception {
        return speak(c, a, b, poetry, style, lang, false);
    }

    private static Pcm speak(Context c, String a, String b, boolean poetry, String style, String lang, boolean force) throws Exception {
        String engine = Prefs.s(c, Prefs.ENGINE);
        File f = cacheFile(c, a, b, poetry, style, lang);
        boolean again = fresh || force;
        if (!again && f.exists() && f.length() > 8) {
            try { return read(f); } catch (Exception ignored) { }
        }
        if (again && f.exists()) f.delete();
        Pcm p = engine.equals("azure") ? azure(c, a, b, poetry, lang) : gemini(c, a, b, style, poetry || style.equals(Prefs.HADITH_STYLE));
        if (p.s.length < p.rate / 5) throw new Exception("The voice service returned almost no audio.");
        write(f, p);
        return p;
    }

    // ---------------- Gemini ----------------

    private static String azVoice(Context c, String lang) {
        return lang.equals("ar") ? Prefs.s(c, Prefs.AZ_VOICE) : "en-US-AndrewMultilingualNeural";
    }

    private static Pcm gemini(Context c, String a, String b, String style, boolean poetry) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings.");
        String text = b == null || b.isEmpty() ? a : a + " <short pause> " + b;
        text = text.replace(" " + HEMI + " ", " <short pause> ").replace(" " + VERSE + " ", "\n\n");

        JSONObject body = new JSONObject()
            .put("model", Prefs.s(c, Prefs.GEM_TTS_MODEL))
            .put("input", new JSONArray().put(new JSONObject()
                .put("type", "user_input")
                .put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text")
                    .put("text", text)
                    .put("annotations", new JSONArray().put(new JSONObject()
                        .put("type", "speech_metadata")
                        .put("style", style)))))))
            .put("response_format", new JSONObject().put("type", "audio"))
            .put("generation_config", new JSONObject()
                .put("speech_config", new JSONArray().put(new JSONObject()
                    .put("voice", Prefs.s(c, Prefs.GEM_VOICE)))));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        byte[] resp;
        try {
            resp = Net.post("https://generativelanguage.googleapis.com/v1beta/interactions", h,
                    body.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Net.HttpError e) {
            // main voice model overloaded even after retries: use the lighter model with the same voice
            if (!Net.busy(e) || poetry || body.optString("model").equals(LITE_TTS)) throw e;
            body.put("model", LITE_TTS);
            resp = Net.post("https://generativelanguage.googleapis.com/v1beta/interactions", h,
                    body.toString().getBytes(StandardCharsets.UTF_8));
        }
        JSONObject root = new JSONObject(new String(resp, StandardCharsets.UTF_8));

        List<String[]> found = new ArrayList<>();   // {base64, mime}
        collectAudio(root, found);
        if (found.isEmpty()) throw new Exception("Gemini returned no audio. Check the TTS model name in Settings.");
        String[] last = found.get(found.size() - 1);
        byte[] audio = Base64.decode(last[0], Base64.DEFAULT);
        int rate = 24000;
        Matcher m = Pattern.compile("rate=(\\d+)").matcher(last[1] == null ? "" : last[1]);
        if (m.find()) rate = Integer.parseInt(m.group(1));
        return decode(audio, rate);
    }

    /** Finds base64 audio anywhere in the answer (works for both the Interactions and generateContent shapes). */
    private static void collectAudio(Object o, List<String[]> out) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String data = j.optString("data", null);
            String type = j.optString("type", "");
            String mime = j.optString("mime_type", j.optString("mimeType", ""));
            if (data != null && data.length() > 200 && (type.equals("audio") || mime.startsWith("audio"))) {
                out.add(new String[]{data, mime});
                return;
            }
            JSONArray names = j.names();
            if (names != null) for (int i = 0; i < names.length(); i++) collectAudio(j.opt(names.optString(i)), out);
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) collectAudio(a.opt(i), out);
        }
    }

    // ---------------- Azure ----------------

    private static Pcm azure(Context c, String a, String b, boolean poetry, String langCode) throws Exception {
        String key = Prefs.s(c, Prefs.AZ_KEY);
        if (key.isEmpty()) throw new Exception("Add your Azure Speech key in Settings.");
        String region = Prefs.s(c, Prefs.AZ_REGION).toLowerCase().replaceAll("\\s+", "");
        String voice = azVoice(c, langCode);
        String lang = voice.length() >= 5 ? voice.substring(0, 5) : "ar-SA";
        String rate = poetry ? "-8%" : "-4%";
        StringBuilder ssml = new StringBuilder();
        ssml.append("<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='").append(lang).append("'>")
            .append("<voice name='").append(voice).append("'>")
            .append("<prosody rate='").append(rate).append("'>")
            .append(esc(a).replace(" " + HEMI + " ", "<break time='650ms'/>").replace(" " + VERSE + " ", "<break time='1100ms'/>"));
        if (b != null && !b.isEmpty()) ssml.append("<break time='650ms'/>").append(esc(b));
        ssml.append("</prosody></voice></speak>");

        Map<String, String> h = new HashMap<>();
        h.put("Ocp-Apim-Subscription-Key", key);
        h.put("Content-Type", "application/ssml+xml");
        h.put("X-Microsoft-OutputFormat", "raw-24khz-16bit-mono-pcm");
        h.put("User-Agent", "Bayt");
        byte[] raw = Net.post("https://" + region + ".tts.speech.microsoft.com/cognitiveservices/v1", h,
                ssml.toString().getBytes(StandardCharsets.UTF_8));
        return decode(raw, 24000);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // ---------------- audio decoding ----------------

    /** WAV (any chunk layout) or raw 16-bit little-endian mono PCM. */
    static Pcm decode(byte[] d, int defaultRate) throws Exception {
        if (d.length > 44 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F') {
            ByteBuffer bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int pos = 12, channels = 1, rate = defaultRate, bits = 16;
            while (pos + 8 <= d.length) {
                String id = new String(d, pos, 4, StandardCharsets.US_ASCII);
                int size = bb.getInt(pos + 4);
                int start = pos + 8;
                if (id.equals("fmt ")) {
                    channels = bb.getShort(start + 2);
                    rate = bb.getInt(start + 4);
                    bits = bb.getShort(start + 14);
                } else if (id.equals("data")) {
                    if (size <= 0 || start + size > d.length) size = d.length - start;
                    if (bits != 16) throw new Exception("Unsupported audio format (" + bits + "-bit).");
                    int frames = size / (2 * Math.max(1, channels));
                    short[] out = new short[frames];
                    for (int i = 0; i < frames; i++) {
                        int sum = 0;
                        for (int ch = 0; ch < channels; ch++) sum += bb.getShort(start + (i * channels + ch) * 2);
                        out[i] = (short) (sum / Math.max(1, channels));
                    }
                    return new Pcm(out, rate);
                }
                pos = start + size + (size & 1);
            }
            throw new Exception("The audio had no data.");
        }
        short[] out = new short[d.length / 2];
        ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
        return new Pcm(out, defaultRate);
    }

    private static void write(File f, Pcm p) {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(p.rate);
            o.writeInt(p.s.length);
            for (short x : p.s) o.writeShort(x);
        } catch (Exception ignored) { }
    }

    private static Pcm read(File f) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            int rate = in.readInt();
            int n = in.readInt();
            short[] s = new short[n];
            for (int i = 0; i < n; i++) s[i] = in.readShort();
            return new Pcm(s, rate);
        }
    }
}
