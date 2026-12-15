package app.bayt;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity {
    static final int BG = 0xFF0F0D0B, CARD = 0xFF1A1714, FIELD = 0xFF221E1A, GOLD = 0xFFC9A45C,
            TXT = 0xFFEDE6DA, MUTE = 0xFF8F857A, RED = 0xFFE0796B, GREEN = 0xFF8CC084, AMBER = 0xFFE5B85C;

    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Typeface arabic;
    private Poem poem;
    private Generator gen;
    private AudioTrack player;
    private String screen = "compose";
    private String libraryKind = "poetry";

    // review fields
    private final List<EditText[]> verseFields = new ArrayList<>();
    private EditText meaningF, titleF, descF, tagsF;
    private CheckBox confirmPd;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        arabic = Renderer.loadFont(this, "Amiri-Regular.ttf");
        if (arabic == null) arabic = Typeface.SERIF;
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        takeShared(getIntent());
        showCompose();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (takeShared(i) && gen == null) showCompose();
    }

    private boolean takeShared(Intent i) {
        if (i != null && i.getBooleanExtra("openStories", false)) {
            Prefs.put(this, Prefs.MODE, "stories");
            return true;
        }
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            String t = i.getStringExtra(Intent.EXTRA_TEXT);
            if (t != null && !t.trim().isEmpty()) {
                Prefs.put(this, Prefs.DRAFT, t);
                Prefs.put(this, Prefs.DRAFT_POET, "");
                return true;
            }
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        if (screen.equals("progress")) return;
        if (screen.equals("compose")) super.onBackPressed();
        else if (screen.equals("result-history")) showLibrary(libraryKind);
        else if (screen.equals("hadith-review") || screen.equals("story-review") || screen.equals("quote-review")) showCompose();
        else if (screen.equals("settings") || screen.equals("library") || screen.equals("review")) showCompose();
        else showCompose();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) player.release();
        ex.shutdownNow();
    }

    // ================================================================== screens

    private void showCompose() {
        String mode = Prefs.s(this, Prefs.MODE, "poetry");
        if (mode.equals("quran")) { showQuran(); return; }
        if (mode.equals("hadith") || mode.equals("tafsir")) { showHadith(); return; }
        if (mode.equals("stories")) { showStories(); return; }
        screen = "compose";
        LinearLayout col = page("Bayt  ·  بيت", true);
        col.addView(modeSwitch("poetry"));
        gap(col, 12);
        col.addView(label("Paste a poem from Diwan, or share it to Bayt. Bayt checks it, adds the tashkeel and "
                + "the meaning, then makes a unique, monetization-safe Short.", 14, MUTE));
        gap(col, 10);
        col.addView(engineLine());
        gap(col, 14);

        LinearLayout pick = card();
        pick.addView(label("Let Bayt pick a poem", 17, GOLD));
        pick.addView(label("Choose what you want; Bayt takes real verses from the open poetry library Qafiyah (qafiyah.com, 340,000+ poems). No AI, no tokens.", 13, MUTE));
        gap(pick, 8);
        pick.addView(label("Theme", 13, MUTE));
        String[][] liveThemes = Finder.cached(this, "themes"), liveEras = Finder.cached(this, "eras");
        if (liveThemes == null || liveEras == null) ex.submit(() -> Finder.refreshLists(this));   // menus match the library next time
        String[] themeNames = Finder.THEMES;   // fixed list with the library's slugs (الغزل = النسيب)
        String[] eraNames = liveEras != null ? liveEras[0] : Finder.ERAS;
        Spinner thS = spinner(themeNames, Prefs.s(this, Prefs.P_THEME, themeNames[0]));
        pick.addView(thS);
        gap(pick, 6);
        pick.addView(label("Era", 13, MUTE));
        Spinner erS = spinner(eraNames, Prefs.s(this, Prefs.P_ERA, eraNames[0]));
        pick.addView(erS);
        gap(pick, 6);
        pick.addView(label("Poet", 13, MUTE));
        Spinner poS = spinner(Finder.POETS, Prefs.s(this, Prefs.P_POET, Finder.POETS[0]));
        pick.addView(poS);
        gap(pick, 6);
        pick.addView(label("How many verses", 13, MUTE));
        String[] counts = {"1", "2", "3", "4"};
        Spinner coS = spinner(counts, Prefs.s(this, Prefs.P_COUNT, "2"));
        pick.addView(coS);
        gap(pick, 10);
        pick.addView(btn("Find a poem", true, v -> {
            if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) { toast("Add your Gemini API key first."); showSettings(); return; }
            String th = (String) thS.getSelectedItem(), er = (String) erS.getSelectedItem(), po = (String) poS.getSelectedItem();
            int n = coS.getSelectedItemPosition() + 1;
            Prefs.put(this, Prefs.P_THEME, th);
            Prefs.put(this, Prefs.P_ERA, er);
            Prefs.put(this, Prefs.P_POET, po);
            Prefs.put(this, Prefs.P_COUNT, String.valueOf(n));
            showBusy("Finding " + (n == 1 ? "a verse" : n + " verses") + " and checking the wording…");
            ex.submit(() -> {
                try {
                    Poem found = Finder.find(this, th, er, po, n);
                    ui.post(() -> runCheck(found));
                } catch (Exception e) {
                    ui.post(() -> { showCompose(); error(e); });
                }
            });
        }));
        col.addView(pick);

        LinearLayout bgc = card();
        bgc.addView(label("Background", 13, MUTE));
        gap(bgc, 8);
        boolean sceneOn = !Prefs.s(this, Prefs.P_BG, "scene").equals("mix");
        LinearLayout bgRow = row();
        bgRow.addView(weight(btn("Poet scene", sceneOn, v -> { Prefs.put(this, Prefs.P_BG, "scene"); showCompose(); })));
        gapH(bgRow, 8);
        bgRow.addView(weight(btn("Classic", !sceneOn, v -> { Prefs.put(this, Prefs.P_BG, "mix"); showCompose(); })));
        bgc.addView(bgRow);
        gap(bgc, 8);
        boolean locked = !Prefs.s(this, Prefs.P_BG_LOCK, "").isEmpty();
        bgc.addView(label(!sceneOn ? "Night sky, parchment, patterns, dunes… a different style every video."
                : locked ? "🔒 Kept: every poem uses the scene you chose. Unlock it from a video's result screen, or here."
                : "A drawn desert night — the poet, his horse, mountains, palms, a campfire under the moon. A new one every video; "
                  + "if you love one, tap “Keep this background” after it's made.", 12, MUTE));
        if (sceneOn && locked) {
            gap(bgc, 6);
            bgc.addView(btn("🔓  Unlock (a new scene every poem)", false, v -> { Prefs.put(this, Prefs.P_BG_LOCK, ""); showCompose(); }));
        }
        col.addView(bgc);
        gap(col, 6);
        col.addView(label("Or paste your own", 15, GOLD));
        gap(col, 6);

        EditText poemF = field("الصق الأبيات هنا — كل شطر في سطر، أو الشطران في سطر واحد بينهما ***", true, 9);
        poemF.setText(Prefs.s(this, Prefs.DRAFT, ""));
        col.addView(poemF);
        gap(col, 10);
        EditText poetF = field("اسم الشاعر (اختياري)", true, 1);
        poetF.setText(Prefs.s(this, Prefs.DRAFT_POET, ""));
        col.addView(poetF);
        gap(col, 16);

        col.addView(btn("Check & prepare", true, v -> {
            String text = poemF.getText().toString();
            Prefs.put(this, Prefs.DRAFT, text);
            Prefs.put(this, Prefs.DRAFT_POET, poetF.getText().toString());
            List<Poem.Verse> vs = Poem.parse(text);
            if (vs.isEmpty()) { toast("Paste at least one Arabic verse."); return; }
            if (vs.size() > 10) { toast("Keep it to 10 verses or fewer — a Short must stay short."); return; }
            if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) {
                toast("Add your Gemini API key first — Bayt needs it to check the poem.");
                showSettings();
                return;
            }
            Poem p = new Poem();
            p.verses = vs;
            p.poet = poetF.getText().toString().trim();
            runCheck(p);
        }));
        gap(col, 10);
        LinearLayout row = row();
        row.addView(weight(btn("History", false, v -> showLibrary())));
        gapH(row, 10);
        row.addView(weight(btn("Clear", false, v -> {
            Prefs.put(this, Prefs.DRAFT, "");
            Prefs.put(this, Prefs.DRAFT_POET, "");
            showCompose();
        })));
        col.addView(row);
    }

    private View modeSwitch(String kind) {
        return kindTabs(kind, k -> { Prefs.put(this, Prefs.MODE, k); showCompose(); });
    }

    interface KindPick { void pick(String kind); }

    private View kindTabs(String kind, KindPick pick) {
        LinearLayout r = row();
        String[][] tabs = {{"poetry", "شعر\nPoetry"}, {"quran", "قرآن\nQuran"}, {"hadith", "حديث\nHadith"}, {"stories", "قصص\nStories"}};
        for (int i = 0; i < tabs.length; i++) {
            final String k = tabs[i][0];
            Button b = btn(tabs[i][1], k.equals(kind), v -> pick.pick(k));
            b.setTextSize(13);
            b.setPadding(dp(4), dp(10), dp(4), dp(10));
            r.addView(weight(b));
            if (i < tabs.length - 1) gapH(r, 6);
        }
        return r;
    }

    static String kindOf(Poem p) {
        if (p == null) return "poetry";
        if (p.story || p.quote) return "stories";
        if (p.hadith) return "hadith";
        return p.isQuran() ? "quran" : "poetry";
    }

    private void showQuran() {
        screen = "compose";
        LinearLayout col = page("Bayt  ·  بيت", true);
        col.addView(modeSwitch("quran"));
        gap(col, 12);
        col.addView(label("Pick a reciter. Each reciter continues from where his last video stopped, so you go through the Quran "
                + "in order — every video is up to 59 seconds. Real recitations and Uthmani text: no AI, no tokens.", 14, MUTE));
        gap(col, 14);

        LinearLayout cv = card();
        cv.addView(label("Reciter", 13, MUTE));
        String[] rnames = new String[Quran.RECITERS.length];
        for (int i = 0; i < rnames.length; i++) rnames[i] = Quran.RECITERS[i][1];
        Spinner reciter = spinner(rnames, "");
        reciter.setSelection(Quran.reciterIndex(Quran.currentReciter(this)));
        cv.addView(reciter);
        gap(cv, 10);
        cv.addView(label("Surah", 13, MUTE));
        String[] names = new String[114];
        for (int i = 0; i < 114; i++) names[i] = (i + 1) + ".  " + Quran.NAMES[i] + "   (" + Quran.COUNTS[i] + " ayat)";
        Spinner surah = spinner(names, "");
        cv.addView(surah);
        gap(cv, 10);
        LinearLayout ft = row();
        LinearLayout fc = new LinearLayout(this);
        fc.setOrientation(LinearLayout.VERTICAL);
        fc.addView(label("From ayah", 13, MUTE));
        EditText from = field("1", false, 1);
        from.setInputType(InputType.TYPE_CLASS_NUMBER);
        fc.addView(from);
        LinearLayout tc = new LinearLayout(this);
        tc.setOrientation(LinearLayout.VERTICAL);
        tc.addView(label("To ayah (optional)", 13, MUTE));
        EditText to = field("—", false, 1);
        to.setInputType(InputType.TYPE_CLASS_NUMBER);
        tc.addView(to);
        ft.addView(weight(fc));
        gapH(ft, 10);
        ft.addView(weight(tc));
        cv.addView(ft);
        gap(cv, 6);
        TextView where = label("", 13, GOLD, arabic);
        cv.addView(where);
        CheckBox fullCb = new CheckBox(this);
        fullCb.setText("Whole surah — a normal landscape YouTube video (16:9), not a Short; scenery changes as it goes");
        fullCb.setTextColor(TXT);
        cv.addView(fullCb);
        cv.addView(label("Leave “To ayah” empty: whole ayat are added until 59 seconds (a Short). If the next ayah is too long, the video "
                + "stops at a pause inside it and the next video starts from there. Fill it in: exactly those ayat, whatever the "
                + "length — over 3 minutes it becomes a normal landscape video.", 12, MUTE));
        gap(cv, 10);
        TextView lenInfo = label("⏱  Working out the length…", 16, GOLD);
        cv.addView(lenInfo);
        col.addView(cv);

        final int[][] saved = new int[1][];
        Runnable load = () -> {
            String folder = Quran.RECITERS[reciter.getSelectedItemPosition()][0];
            int[] pos = Quran.position(this, folder);
            saved[0] = pos;
            if (pos != null) {
                surah.setSelection(pos[0] - 1);
                from.setText(String.valueOf(pos[1]));
                where.setText("يكمل من حيث توقف: " + Quran.surahTitle(pos[0]) + "، الآية " + Quran.digits(pos[1])
                        + (pos[2] > 0 ? " (من منتصفها)" : ""));
            } else {
                surah.setSelection(0);
                from.setText("1");
                where.setText("أول مرة مع هذا القارئ — يبدأ من حيث تختار.");
            }
        };
        load.run();
        Runnable length = () -> quranLength(lenInfo, Quran.RECITERS[reciter.getSelectedItemPosition()][0],
                surah.getSelectedItemPosition() + 1, from.getText().toString().trim(), to.getText().toString().trim(), fullCb.isChecked());
        reciter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            boolean first = true;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View vw, int pos, long id) {
                if (first) { first = false; return; }
                Prefs.put(MainActivity.this, Prefs.Q_RECITER, Quran.RECITERS[pos][0]);
                load.run();
                length.run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        surah.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View vw, int pos, long id) { length.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        from.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) { length.run(); }
        });
        fullCb.setOnCheckedChangeListener((cbx, on) -> length.run());
        to.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) { length.run(); }
        });
        length.run();

        LinearLayout trc = card();
        trc.addView(label("Translation under the ayat (choose up to 2)", 13, MUTE));
        List<String> chosen = new ArrayList<>(java.util.Arrays.asList(Prefs.s(this, Prefs.Q_TR, "").split(",")));
        chosen.removeIf(String::isEmpty);
        for (String[] tr : Quran.TRANSLATIONS) {
            CheckBox cb = new CheckBox(this);
            cb.setText(tr[1]);
            cb.setTextColor(TXT);
            cb.setChecked(chosen.contains(tr[0]));
            cb.setOnCheckedChangeListener((b, on) -> {
                List<String> cur = new ArrayList<>(java.util.Arrays.asList(Prefs.s(this, Prefs.Q_TR, "").split(",")));
                cur.removeIf(String::isEmpty);
                if (on && !cur.contains(tr[0])) {
                    if (cur.size() >= 2) { toast("Up to 2 translations, so the screen stays readable."); b.setChecked(false); return; }
                    cur.add(tr[0]);
                } else if (!on) cur.remove(tr[0]);
                Prefs.put(this, Prefs.Q_TR, TextUtils.join(",", cur));
            });
            trc.addView(cb);
        }
        trc.addView(label("The title, description and hashtags mention the languages, so more people find the video.", 12, MUTE));
        col.addView(trc);

        LinearLayout bgc = card();
        bgc.addView(label("Background", 13, MUTE));
        RadioGroup bgGroup = new RadioGroup(this);
        RadioButton bNature = radio("Nature scenes — real landscape photos with gentle motion");
        RadioButton bClassic = radio("Classic designs — night sky, patterns, light");
        bgGroup.addView(bNature);
        bgGroup.addView(bClassic);
        boolean natureOn = Prefs.s(this, Prefs.Q_BG, "nature").equals("nature");
        (natureOn ? bNature : bClassic).setChecked(true);
        bgGroup.setOnCheckedChangeListener((g2, id) -> Prefs.put(this, Prefs.Q_BG, id == bNature.getId() ? "nature" : "classic"));
        bgc.addView(bgGroup);
        bgc.addView(label("Photos come from Wikimedia Commons' featured pictures — free, no key needed. The photographer is credited in the description.", 12, MUTE));
        col.addView(bgc);

        col.addView(btn("Make the video", true, v -> {
            int s = surah.getSelectedItemPosition() + 1;
            int max = Quran.COUNTS[s - 1];
            int a;
            try { a = Integer.parseInt(from.getText().toString().trim()); } catch (Exception e) { toast("Enter the first ayah number."); return; }
            if (a < 1 || a > max) { toast(Quran.surahTitle(s) + " has " + max + " ayat."); return; }
            String folder = Quran.RECITERS[reciter.getSelectedItemPosition()][0];
            Prefs.put(this, Prefs.Q_RECITER, folder);
            if (fullCb.isChecked()) {
                poem = Quran.spec(s, 1, max);
                poem.reciter = folder;
                poem.fullSurah = true;
                for (String e : Prefs.s(this, Prefs.Q_TR, "").split(",")) if (!e.isEmpty()) poem.translations.add(e);
                startGenerate();
                return;
            }
            String toText = to.getText().toString().trim();
            if (!toText.isEmpty()) {   // an exact range: every ayah from..to, no 59-second limit
                int b;
                try { b = Integer.parseInt(toText); } catch (Exception e) { toast("Check the last ayah number."); return; }
                if (b < a || b > max) { toast("“To ayah” must be between " + a + " and " + max + "."); return; }
                poem = Quran.spec(s, a, b);
                poem.reciter = folder;
                poem.rangeTo = b;
                for (String e : Prefs.s(this, Prefs.Q_TR, "").split(",")) if (!e.isEmpty()) poem.translations.add(e);
                startGenerate();
                return;
            }
            poem = Quran.spec(s, a, a);
            poem.reciter = folder;
            for (String e : Prefs.s(this, Prefs.Q_TR, "").split(",")) if (!e.isEmpty()) poem.translations.add(e);
            poem.quranTo = 0;   // decided by the 59-second limit
            int[] pos = saved[0];
            if (pos != null && pos[0] == s && pos[1] == a) {   // continuing inside a long ayah
                poem.startWord = pos[2];
                poem.startOffsetMs = pos[3];
            }
            startGenerate();
        }));
        gap(col, 10);
        col.addView(btn("History", false, v -> showLibrary()));
        gap(col, 14);
        LinearLayout note = card();
        note.addView(label("Post these on your separate Quran channel, not the poetry channel, so the poetry channel's monetization stays safe.", 13, MUTE));
        col.addView(note);
    }

    private int lengthToken = 0;

    /** Shows how long the video will be before anything is made (Quran.com's timing for this reciter, kept per surah). */
    private void quranLength(TextView out, String folder, int s, String fromText, String toText, boolean full) {
        final int token = ++lengthToken;
        int a0;
        try { a0 = Integer.parseInt(fromText); } catch (Exception e) { a0 = 1; }
        final int a = Math.max(1, Math.min(Quran.COUNTS[s - 1], a0));
        int b0 = 0;
        try { b0 = Integer.parseInt(toText); } catch (Exception ignored) { }
        final int b = b0;
        out.setText("⏱  Working out the length…");
        ex.submit(() -> {
            String msg;
            try {
                double[][] r = Quran.ayahSeconds(this, folder, s);
                double[] d = r[0];
                boolean exact = r[1][0] == 1;
                double gap = 0.45, basmala = 5.5;
                String about = exact ? "" : " (estimated)";
                if (!full && b > 0) {
                    if (b < a || b > d.length) msg = "⏱  “To ayah” must be between " + a + " and " + d.length + ".";
                    else {
                        double t = 0.15 + 1.2 + (Quran.needsBasmala(s, a) ? basmala + gap : 0);
                        for (int k = a; k <= b; k++) t += d[k - 1] + gap;
                        msg = "⏱  Ayat " + a + "–" + b + ": about " + (t < 60 ? Math.round(t) + " seconds" : mmss(t)) + about
                                + (t > 180 ? "\n🎬  Normal YouTube video (landscape 16:9)" : t > 60 ? "\n📱  YouTube Short (portrait 9:16) — over a minute"
                                : "\n📱  YouTube Short (portrait 9:16)")
                                + (t > 15 * 60 ? "\n⚠  Over 15 minutes — too long for the app. Choose fewer ayat." : "");
                    }
                } else if (full) {
                    double t = 0.15 + 1.2 + (Quran.needsBasmala(s, 1) ? basmala + gap : 0);
                    for (double x : d) t += x + gap;
                    msg = "⏱  Whole surah: about " + mmss(t) + about + "\n🎬  Normal YouTube video (landscape 16:9)"
                            + (t > 15 * 60 ? "\n⚠  Over 15 minutes — too long for the app. Pick a shorter surah." : "");
                } else {
                    double t = 0.15 + 1.2 + (Quran.needsBasmala(s, a) ? basmala + gap : 0);
                    int last = a - 1;
                    boolean cut = false;
                    for (int k = a; k <= d.length; k++) {
                        double add = d[k - 1] + (k > a ? gap : 0);
                        if (t + add > 59.0) { if (k == a) { cut = true; t = 59; last = a; } break; }
                        t += add;
                        last = k;
                    }
                    String range = cut ? "part of ayah " + a + " (it's very long)"
                            : last == a ? "ayah " + a : "ayat " + a + "–" + last;
                    msg = "⏱  Short: about " + Math.round(Math.min(59, t)) + " seconds" + about + "  ·  " + range
                            + (last >= d.length && !cut ? "  ·  ends with the surah" : "") + "\n📱  YouTube Short (portrait 9:16)";
                }
            } catch (Exception e) {
                msg = full ? "⏱  Couldn't get the length now (no internet?)  ·  🎬 landscape video"
                        : "⏱  Up to 59 seconds  ·  📱 YouTube Short";
            }
            final String m = msg;
            ui.post(() -> { if (token == lengthToken) out.setText(m); });
        });
    }

    private static String mmss(double sec) {
        long t = Math.round(sec);
        return t >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
                : String.format(Locale.US, "%d:%02d min", t / 60, t % 60);
    }

    private void showStories() {
        screen = "compose";
        LinearLayout col = page("Bayt  ·  بيت", true);
        col.addView(modeSwitch("stories"));
        gap(col, 12);
        boolean isAr = Prefs.s(this, Prefs.S_LANG, "en").equals("ar");
        col.addView(label(isAr ? "Arabic quotes by famous Arabs of every era — real sayings, checked for who really said them. "
                + "The video is just the quote over a calm photo." : "Strange events that really happened — a new one every day. "
                + "Written only from the Wikipedia article, nothing invented, and you review it first.", 14, MUTE));
        gap(col, 14);

        LinearLayout lc = card();
        lc.addView(label("Language", 13, MUTE));
        gap(lc, 8);
        LinearLayout seg = row();
        Button enB = btn("English", !isAr, v -> { Prefs.put(this, Prefs.S_LANG, "en"); showStories(); });
        Button arB = btn("مقولات عربية", isAr, v -> { Prefs.put(this, Prefs.S_LANG, "ar"); showStories(); });
        enB.setTextSize(15);
        arB.setTextSize(17);
        arB.setTypeface(arabic);
        seg.addView(weight(enB));
        gapH(seg, 8);
        seg.addView(weight(arB));
        lc.addView(seg);
        gap(lc, 10);
        TextView hint = label(isAr ? "مقولات لمشاهير العرب من كل العصور: من الجاهلية وصدر الإسلام إلى العصر العباسي والأندلس وحتى العصر الحديث."
                : "Strange stories (English), from Wikipedia's list of unusual articles.", isAr ? 15 : 13, MUTE, isAr ? arabic : null);
        if (isAr) { hint.setGravity(Gravity.RIGHT); hint.setTextDirection(View.TEXT_DIRECTION_RTL); }
        lc.addView(hint);
        col.addView(lc);
        gap(col, 12);

        if (isAr) {
            LinearLayout qc = card();
            qc.addView(label("Topic or person (optional) — e.g. الصبر، الصداقة، جبران خليل جبران", 13, MUTE));
            EditText topic = field("اتركه فارغًا لمقولات متنوعة", true, 1);
            topic.setText(Prefs.s(this, Prefs.QT_TOPIC, ""));
            qc.addView(topic);
            col.addView(qc);
            gap(col, 8);

            LinearLayout tc = card();
            tc.addView(label("🔥 Trending Arabs now", 15, GOLD));
            tc.addView(label("The 3 most-read famous Arabs (writers, poets, thinkers and others with known sayings) on Arabic Wikipedia "
                    + "in the last 2 days. Free — no Gemini used. Tap one to get 3 of their quotes.", 12, MUTE));
            gap(tc, 6);
            TextView tStat = label("", 12, MUTE);
            LinearLayout tBox = new LinearLayout(this);
            tBox.setOrientation(LinearLayout.VERTICAL);
            tc.addView(btn("Show the top 3 trending", false, v -> loadTrends(false, tBox, tStat, topic)));
            tc.addView(tStat);
            tc.addView(tBox);
            col.addView(tc);
            gap(col, 8);
            col.addView(btn("Find 3 quotes", true, v -> {
                Prefs.put(this, Prefs.QT_TOPIC, topic.getText().toString().trim());
                runQuoteFind(topic.getText().toString().trim());
            }));
            gap(col, 8);
            if (lastQuotes != null) {
                for (Quotes.Cand q : lastQuotes) {
                    LinearLayout k = card();
                    TextView qt = label("«" + q.quote + "»", 20, TXT, arabic);
                    qt.setGravity(Gravity.RIGHT);
                    qt.setTextDirection(View.TEXT_DIRECTION_RTL);
                    qt.setLineSpacing(0, 1.3f);
                    k.addView(qt);
                    TextView who = label("— " + q.person + (q.era.isEmpty() ? "" : "  ·  " + q.era)
                            + (q.source.isEmpty() ? "" : "\n" + q.source), 15, GOLD, arabic);
                    who.setGravity(Gravity.RIGHT);
                    who.setTextDirection(View.TEXT_DIRECTION_RTL);
                    k.addView(who);
                    gap(k, 8);
                    k.addView(btn("Choose the photo", true, vv -> openQuote(q)));
                    col.addView(k);
                }
                gap(col, 8);
            }
        } else {
            col.addView(btn("Today's strange story", true, v -> runStoryPick(true)));
            gap(col, 8);
            col.addView(btn("Another story", false, v -> runStoryPick(false)));
            gap(col, 8);
        }
        col.addView(btn("History", false, v -> showLibrary("stories")));
        gap(col, 12);

        LinearLayout rm = card();
        CheckBox remind = new CheckBox(this);
        remind.setText("Remind me every day to make the day's story");
        remind.setTextColor(TXT);
        remind.setChecked(Prefs.s(this, Prefs.S_REMIND, "no").equals("yes"));
        rm.addView(remind);
        String[] hours = new String[24];
        for (int i = 0; i < 24; i++) hours[i] = String.format(Locale.US, "%02d:00", i);
        Spinner hour = spinner(hours, "");
        int hsel = 18;
        try { hsel = Integer.parseInt(Prefs.s(this, Prefs.S_HOUR, "18")); } catch (Exception ignored) { }
        hour.setSelection(hsel);
        rm.addView(hour);
        rm.addView(label("Uses a light daily alarm — no background work, no battery drain.", 12, MUTE));
        Runnable apply = () -> {
            Prefs.put(this, Prefs.S_REMIND, remind.isChecked() ? "yes" : "no");
            Prefs.put(this, Prefs.S_HOUR, String.valueOf(hour.getSelectedItemPosition()));
            if (remind.isChecked() && android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
            DailyReminder.schedule(this);
        };
        remind.setOnCheckedChangeListener((b, on) -> apply.run());
        hour.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            boolean first = true;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View vw, int pos, long id) { if (first) { first = false; return; } apply.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        col.addView(rm);
    }

    private List<Quotes.Cand> lastQuotes;

    /** Fills box in place (no jump to the top). Runs only on tap; cached 6 hours. Tapping a name finds 3 of their quotes. */
    private void loadTrends(boolean fresh, LinearLayout box, TextView stat, EditText topic) {
        stat.setText("Checking who is trending…");
        ex.submit(() -> {
            try {
                List<Trends.Person> ps = Trends.top3(this, "arab", fresh);
                ui.post(() -> {
                    box.removeAllViews();
                    stat.setText("");
                    for (Trends.Person p : ps) {
                        gap(box, 6);
                        Button b = btn(p.name, true, v -> {
                            topic.setText(p.name);
                            Prefs.put(this, Prefs.QT_TOPIC, p.name);
                            runQuoteFind(p.name);
                        });
                        b.setTypeface(arabic);
                        b.setTextSize(17);
                        box.addView(b);
                        TextView about = label((p.about.isEmpty() ? "" : p.about + "\n") + Trends.why(p), 12, MUTE, arabic);
                        about.setGravity(Gravity.RIGHT);
                        box.addView(about);
                    }
                    gap(box, 6);
                    box.addView(btn("Refresh the trending list", false, v -> loadTrends(true, box, stat, topic)));
                });
            } catch (Throwable e) {
                ui.post(() -> stat.setText("Could not get the trending list: " + e.getMessage()));
            }
        });
    }

    /** Like Reel: find photos that match the quote (portrait, art of the era, the mood), then review. */
    private void openQuote(Quotes.Cand q) {
        poem = Quotes.toPoem(q);
        final Poem p = poem;
        showBusy("Finding free photos that match the quote…");
        ex.submit(() -> {
            List<ImageFinder.Cand> cands = new ArrayList<>();
            try { cands = ImageFinder.findQuote(q.portraitQ, q.eraQ, q.themeQ); } catch (Throwable ignored) { }
            final List<ImageFinder.Cand> got = cands;
            ui.post(() -> {
                p.qCands = got;
                p.qPick = got.isEmpty() ? -1 : 0;
                if (poem == p) showQuoteReview();
            });
        });
    }

    private EditText qQuoteF, qPersonF, qInfoF;
    private final java.util.Map<String, Bitmap> thumbs = new java.util.HashMap<>();
    private static final int REQ_PHOTO = 79;

    private void collectQuote() {
        if (qQuoteF == null || poem == null || !poem.quote) return;
        poem.qText = qQuoteF.getText().toString().trim();
        poem.qPerson = qPersonF.getText().toString().trim();
        poem.qInfo = qInfoF.getText().toString().trim();
    }

    private void showQuoteReview() {
        screen = "quote-review";
        final Poem p = poem;
        LinearLayout col = page("Review the quote", false);
        LinearLayout cv = card();
        cv.addView(label("Quote", 13, MUTE));
        qQuoteF = field("", true, 3);
        qQuoteF.setText(p.qText);
        cv.addView(qQuoteF);
        gap(cv, 6);
        cv.addView(label("Who said it", 13, MUTE));
        qPersonF = field("", true, 1);
        qPersonF.setText(p.qPerson);
        cv.addView(qPersonF);
        gap(cv, 6);
        cv.addView(label("Era and source (optional)", 13, MUTE));
        qInfoF = field("", true, 1);
        qInfoF.setText(p.qInfo);
        cv.addView(qInfoF);
        gap(cv, 10);
        cv.addView(label("Background", 13, MUTE));
        LinearLayout bgr = row();
        bgr.addView(weight(btn("📷 Photo", p.qPick >= 0, v -> {
            if (p.qCands.isEmpty()) { toast("No photo found — search below, or use a drawn background."); return; }
            collectQuote();
            p.qPick = Math.max(0, p.qPick);
            showQuoteReview();
        })));
        gapH(bgr, 6);
        bgr.addView(weight(btn("🎨 Drawn background", p.qPick < 0, v -> {
            collectQuote();
            p.qPick = -1;
            showQuoteReview();
        })));
        cv.addView(bgr);
        addQuotePhotoRow(cv, p);
        col.addView(cv);
        gap(col, 10);
        col.addView(btn("Make the video", true, v -> {
            collectQuote();
            if (p.qText.isEmpty() || p.qPerson.isEmpty()) { toast("The quote and who said it can't be empty."); return; }
            Poem fresh = Quotes.toPoem(qCandOf(p));
            fresh.qCands = p.qCands;
            fresh.qPick = p.qPick;
            poem = fresh;
            startGenerate();
        }));
    }

    private static Quotes.Cand qCandOf(Poem p) {
        Quotes.Cand q = new Quotes.Cand();
        q.quote = p.qText;
        q.person = p.qPerson;
        String[] parts = p.qInfo.split("\\s*·\\s*", 2);
        q.era = parts.length > 0 ? parts[0].trim() : "";
        q.source = parts.length > 1 ? parts[1].trim() : "";
        return q;
    }

    /** The chosen photo, Next photo / No photo, a search box and "upload my own photo" — as in Reel. */
    private void addQuotePhotoRow(LinearLayout cv, Poem p) {
        gap(cv, 8);
        ImageFinder.Cand cd = p.qPick >= 0 && p.qPick < p.qCands.size() ? p.qCands.get(p.qPick) : null;
        if (p.qCands.isEmpty()) {
            cv.addView(label("No free-licence photo found — a drawn background is used."
                    + (ImageFinder.lastError.isEmpty() ? "" : "\n(" + ImageFinder.lastError + ")"), 12, MUTE));
        } else {
            LinearLayout r = row();
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable tb = new GradientDrawable();
            tb.setCornerRadius(dp(10));
            tb.setColor(0xFF2A2622);
            iv.setBackground(tb);
            iv.setClipToOutline(true);
            r.addView(iv, new LinearLayout.LayoutParams(dp(84), dp(150)));
            gapH(r, 12);
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.addView(label(cd == null ? "No photo — a drawn background is used." : (p.qPick + 1) + " of " + p.qCands.size() + "  ·  " + cd.credit, 12, MUTE));
            gap(side, 6);
            LinearLayout br = row();
            br.addView(weight(small("Next photo", v -> {
                collectQuote();
                p.qPick = (Math.max(-1, p.qPick) + 1) % p.qCands.size();
                showQuoteReview();
            })));
            gapH(br, 6);
            br.addView(weight(small(cd == null ? "Use photo" : "No photo", v -> {
                collectQuote();
                p.qPick = cd == null ? 0 : -1;
                showQuoteReview();
            })));
            side.addView(br);
            r.addView(side, new LinearLayout.LayoutParams(0, -2, 1));
            cv.addView(r);
            if (cd != null) loadThumb(iv, cd.thumb.isEmpty() ? cd.url : cd.thumb);
        }
        gap(cv, 6);
        cv.addView(small("Upload my own photo", v -> {
            collectQuote();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_PHOTO);
        }));
        gap(cv, 6);
        final EditText f = plain("Search other photos (English words, e.g. sunrise mountains)", "");
        cv.addView(f);
        cv.addView(small("Search photos", v -> {
            String q = f.getText().toString().trim();
            if (q.isEmpty()) { toast("Type what the photo should show."); return; }
            collectQuote();
            toast("Searching…");
            ex.submit(() -> {
                List<ImageFinder.Cand> r = ImageFinder.findWith(q);
                ui.post(() -> {
                    if (r.isEmpty()) { toast("Nothing found. " + ImageFinder.lastError); return; }
                    p.qCands = r;
                    p.qPick = 0;
                    if (poem == p && screen.equals("quote-review")) showQuoteReview();
                });
            });
        }));
    }

    private void loadThumb(ImageView iv, String url) {
        Bitmap have = thumbs.get(url);
        if (have != null) { iv.setImageBitmap(have); return; }
        ex.submit(() -> {
            try {
                byte[] b;
                if (url.startsWith("/")) b = java.nio.file.Files.readAllBytes(new java.io.File(url).toPath());
                else {
                    java.util.Map<String, String> h = new java.util.HashMap<>();
                    h.put("User-Agent", Story.UA);
                    b = Net.get(url, h);
                }
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / s > 400) s *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = s;
                Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
                if (bm == null) return;
                thumbs.put(url, bm);
                ui.post(() -> iv.setImageBitmap(bm));
            } catch (Exception ignored) { }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PHOTO || res != Activity.RESULT_OK || data == null || data.getData() == null || poem == null || !poem.quote) return;
        final Poem p = poem;
        final Uri uri = data.getData();
        ex.submit(() -> {
            try {
                java.io.File dir = new java.io.File(getFilesDir(), "photos");
                dir.mkdirs();
                java.io.File f = new java.io.File(dir, "own_" + System.currentTimeMillis() + ".img");
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                if (o.outWidth <= 0) throw new Exception("not an image");
                ImageFinder.Cand cd = new ImageFinder.Cand();
                cd.url = f.getAbsolutePath();
                cd.thumb = cd.url;
                cd.credit = ImageFinder.OWN_PHOTO;
                ui.post(() -> {
                    p.qCands.add(0, cd);
                    p.qPick = 0;
                    if (poem == p && screen.equals("quote-review")) showQuoteReview();
                });
            } catch (Exception e) { ui.post(() -> toast("Could not read that image.")); }
        });
    }

    private void runQuoteFind(String topic) {
        if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) { toast("Add your Gemini key in Settings first."); showSettings(); return; }
        showBusy("Finding 3 real Arabic quotes and checking who said them…");
        ex.submit(() -> {
            try {
                List<Quotes.Cand> q = Quotes.find(this, topic);
                ui.post(() -> { lastQuotes = q; showStories(); });
            } catch (Exception e) {
                ui.post(() -> { showStories(); error(e); });
            }
        });
    }

    private void runStoryPick(boolean today) {
        if (Prefs.s(this, Prefs.GEM_KEY).isEmpty()) { toast("Add your Gemini key in Settings first."); showSettings(); return; }
        String lang = Prefs.s(this, Prefs.S_LANG, "en");
        showBusy(today ? "Finding today's strange story and writing the narration…" : "Finding another strange story…");
        ex.submit(() -> {
            try {
                Poem p = Story.prepare(this, lang, today);
                ui.post(() -> { poem = p; showStoryReview(); });
            } catch (Exception e) {
                ui.post(() -> { showCompose(); error(e); });
            }
        });
    }

    private void showStoryReview() {
        screen = "story-review";
        LinearLayout col = page("Review the story", false);
        boolean ar = poem.lang.equals("ar");
        LinearLayout top = card();
        top.addView(label(poem.poet, 20, GOLD, ar ? arabic : null));
        TextView src = label("Source: Wikipedia — " + poem.sourceTitle + "  ↗", 13, MUTE);
        src.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(poem.sourceUrl))); } catch (Exception ignored) { }
        });
        top.addView(src);
        col.addView(top);

        LinearLayout sc = card();
        sc.addView(label("Narration — written only from the article. Check it and edit if you like.", 13, MUTE));
        EditText script = ar ? field("القصة", true, 7) : field("Story", false, 7);
        if (!ar) { script.setTextSize(17); script.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); }
        script.setText(poem.meaning);
        sc.addView(script);
        col.addView(sc);

        LinearLayout cap = card();
        cap.addView(label("YouTube title", 13, MUTE));
        EditText title = ar ? field("العنوان", true, 1) : field("Title", false, 1);
        title.setText(poem.title);
        cap.addView(title);
        gap(cap, 8);
        cap.addView(label("Description", 13, MUTE));
        EditText desc = ar ? field("الوصف", true, 3) : field("Description", false, 3);
        desc.setText(poem.description);
        cap.addView(desc);
        gap(cap, 8);
        cap.addView(label("Hashtags", 13, MUTE));
        EditText tags = ar ? field("قصص", true, 1) : field("strange", false, 1);
        tags.setText(TextUtils.join(" ", poem.tags));
        cap.addView(tags);
        col.addView(cap);

        LinearLayout safe = card();
        safe.addView(status(GREEN, "Advertiser-friendly topic (gore, tragedies and similar are skipped)."));
        safe.addView(status(GREEN, "Facts come only from the Wikipedia article, credited in the description with the photo credits."));
        long last = Generator.lastMade(this, poem.id());
        if (last > 0) safe.addView(status(AMBER, "You already made this story on " + date(last) + "."));
        col.addView(safe);

        col.addView(btn("Make the video", true, v -> {
            poem.meaning = script.getText().toString().trim();
            poem.title = title.getText().toString().trim();
            poem.description = desc.getText().toString().trim();
            List<String> t = new ArrayList<>();
            for (String x : tags.getText().toString().split("[\\s,،]+")) {
                x = x.replace("#", "").trim();
                if (!x.isEmpty() && t.size() < 5) t.add(x);
            }
            poem.tags = t;
            if (poem.wordCount(poem.meaning) < 40) { toast("The story is too short."); return; }
            if (poem.title.isEmpty()) { toast("Add a title."); return; }
            startGenerate();
        }));
        gap(col, 8);
        col.addView(btn("Skip — pick a different story", false, v -> {
            Story.markUsed(this, poem.sourceTitle);
            runStoryPick(false);
        }));
    }

    private void showHadith() {
        screen = "compose";
        LinearLayout col = page("Bayt  ·  بيت", true);
        col.addView(modeSwitch("hadith"));
        gap(col, 12);
        col.addView(label("Authentic hadith, word for word from the collection with full tashkeel — no AI writes or changes "
                + "the text. Only hadiths where every word carries its harakat are used, so the voice never guesses. "
                + "You can listen and check the pronunciation before the video is made.", 14, MUTE));
        gap(col, 14);

        LinearLayout bc = card();
        bc.addView(label("Collection", 13, MUTE));
        String[] names = new String[Hadith.BOOKS.length];
        for (int i = 0; i < names.length; i++) names[i] = Hadith.BOOKS[i][1] + "  —  " + Hadith.BOOKS[i][2];
        Spinner book = spinner(names, "");
        int bi = 0;
        for (int i = 0; i < Hadith.BOOKS.length; i++) if (Hadith.BOOKS[i][0].equals(Prefs.s(this, Prefs.H_BOOK, "nawawi"))) bi = i;
        book.setSelection(bi);
        bc.addView(book);
        gap(bc, 10);
        bc.addView(label("Hadith number (leave empty: Bayt picks the next one that fits a Short and can be read perfectly)", 13, MUTE));
        EditText num = field("e.g. 13", false, 1);
        num.setInputType(InputType.TYPE_CLASS_NUMBER);
        bc.addView(num);
        col.addView(bc);

        LinearLayout trc = card();
        trc.addView(label("Translation under the hadith (choose up to 2)", 13, MUTE));
        List<String> chosen = new ArrayList<>(java.util.Arrays.asList(Prefs.s(this, Prefs.H_TR, "").split(",")));
        chosen.removeIf(String::isEmpty);
        for (String[] lg : Hadith.LANGS) {
            CheckBox cb = new CheckBox(this);
            cb.setText(lg[1]);
            cb.setTextColor(TXT);
            cb.setChecked(chosen.contains(lg[0]));
            cb.setOnCheckedChangeListener((b, on) -> {
                List<String> cur = new ArrayList<>(java.util.Arrays.asList(Prefs.s(this, Prefs.H_TR, "").split(",")));
                cur.removeIf(String::isEmpty);
                if (on && !cur.contains(lg[0])) {
                    if (cur.size() >= 2) { toast("Up to 2 translations, so the screen stays readable."); b.setChecked(false); return; }
                    cur.add(lg[0]);
                } else if (!on) cur.remove(lg[0]);
                Prefs.put(this, Prefs.H_TR, TextUtils.join(",", cur));
            });
            trc.addView(cb);
        }
        trc.addView(label("Urdu and Indonesian exist for Bukhari and Muslim; An-Nawawi has English, Turkish, French and Bangla; "
                + "Qudsi has English and French. There is no Hindi translation of these collections — Urdu is the closest.", 12, MUTE));
        col.addView(trc);

        LinearLayout pc = card();
        CheckBox check = new CheckBox(this);
        check.setText("Check the pronunciation by ear (Gemini listens to every part and re-records any word that's off)");
        check.setTextColor(TXT);
        check.setChecked(!Prefs.s(this, Prefs.H_CHECK, "yes").equals("no"));
        check.setOnCheckedChangeListener((b, on) -> Prefs.put(this, Prefs.H_CHECK, on ? "yes" : "no"));
        pc.addView(check);
        pc.addView(label("Recommended. It uses a little of your Gemini quota (a few seconds of audio per part), and each "
                + "checked recording is saved, so it's never paid twice.", 12, MUTE));
        col.addView(pc);

        col.addView(btn("Get the hadith", true, v -> {
            String id = Hadith.BOOKS[book.getSelectedItemPosition()][0];
            Prefs.put(this, Prefs.H_BOOK, id);
            int n = 0;
            String ns = num.getText().toString().trim();
            if (!ns.isEmpty()) {
                try { n = Integer.parseInt(ns); } catch (Exception e) { toast("Check the hadith number."); return; }
            }
            if (Prefs.s(this, Prefs.GEM_KEY).isEmpty() && Prefs.s(this, Prefs.ENGINE).equals("gemini")) {
                toast("Add your Gemini key in Settings first."); showSettings(); return;
            }
            runHadithPick(id, n);
        }));
        gap(col, 10);
        col.addView(btn("History", false, v -> showLibrary("hadith")));
    }

    private void runHadithPick(String id, int n) {
        List<String> langs = new ArrayList<>();
        for (String l : Prefs.s(this, Prefs.H_TR, "").split(",")) if (!l.isEmpty()) langs.add(l);
        showBusy(n > 0 ? "Loading hadith " + n + "…" : "Finding a hadith that fits a Short and is fully diacritized…");
        ex.submit(() -> {
            try {
                Poem p = Hadith.pick(this, id, n, langs);
                ui.post(() -> { poem = p; showHadithReview(); });
            } catch (Exception e) {
                ui.post(() -> { showCompose(); error(e); });
            }
        });
    }

    private volatile boolean hadithWorking = false;

    private void showHadithReview() {
        screen = "hadith-review";
        LinearLayout col = page("Review the hadith", false);
        String[] b = Hadith.book(poem.hBook);
        LinearLayout hc = card();
        hc.addView(label(b[1] + "  ·  " + b[2] + "  ·  #" + poem.hNo, 14, GOLD, arabic));
        Typeface af = Renderer.loadFont(this, "Amiri-Regular.ttf");
        TextView ht = label(poem.hText, 23, TXT, af == null ? arabic : af);
        ht.setGravity(Gravity.RIGHT);
        ht.setTextDirection(View.TEXT_DIRECTION_RTL);
        ht.setLineSpacing(0, 1.45f);
        ht.setTextIsSelectable(true);
        hc.addView(ht);
        if (!poem.hSrc.isEmpty()) hc.addView(label(poem.hSrc, 15, MUTE, arabic));
        gap(hc, 6);
        hc.addView(label("The text is exactly as in the collection — it can't be edited here, so nothing is ever changed by mistake.", 12, MUTE));
        col.addView(hc);

        if (!poem.hTr.isEmpty()) {
            LinearLayout tc = card();
            for (int i = 0; i < poem.hTr.size(); i++) {
                tc.addView(label(Hadith.langName(poem.translations.get(i)), 13, GOLD));
                TextView tv = label(poem.hTr.get(i), 15, TXT);
                tv.setTextIsSelectable(true);
                tc.addView(tv);
                gap(tc, 6);
            }
            col.addView(tc);
        } else if (!Prefs.s(this, Prefs.H_TR, "").isEmpty()) {
            col.addView(status(AMBER, "The translation you chose doesn't exist for this collection, so none is shown."));
        }

        LinearLayout pc = card();
        pc.addView(label("Pronunciation", 15, GOLD));
        TextView st = label(Hadith.checkOn(this)
                ? "Listen before you make the video: the hadith is recorded in one take, then checked by ear against the tashkeel."
                : "Pronunciation check is off (or no Gemini key) — listen carefully yourself.", 13, MUTE);
        pc.addView(st);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        pc.addView(results);
        gap(pc, 8);
        pc.addView(btn("▶  Listen & check the pronunciation", false, v -> hadithListen(st, results, false, false)));
        col.addView(pc);

        LinearLayout cap = card();
        cap.addView(label("YouTube title", 13, MUTE));
        EditText title = field("العنوان", true, 1);
        title.setText(poem.title);
        cap.addView(title);
        gap(cap, 8);
        cap.addView(label("Description", 13, MUTE));
        EditText desc = field("الوصف", true, 3);
        desc.setText(poem.description);
        cap.addView(desc);
        gap(cap, 8);
        cap.addView(label("Hashtags", 13, MUTE));
        EditText tags = field("حديث", true, 1);
        tags.setText(TextUtils.join(" ", poem.tags));
        cap.addView(tags);
        col.addView(cap);

        Runnable save = () -> {
            poem.title = title.getText().toString().trim();
            poem.description = desc.getText().toString().trim();
            List<String> t = new ArrayList<>();
            for (String x : tags.getText().toString().split("[\\s,،]+")) {
                x = x.replace("#", "").trim();
                if (!x.isEmpty() && t.size() < 5) t.add(x);
            }
            poem.tags = t;
        };
        col.addView(btn("Make the video", true, v -> {
            if (hadithWorking) { toast("Wait — still recording."); return; }
            save.run();
            if (poem.title.isEmpty()) { toast("Add a title."); return; }
            startGenerate();
        }));
        gap(col, 8);
        col.addView(btn("Another hadith", false, v -> {
            if (hadithWorking) return;
            Hadith.markUsed(this, poem);   // skip this one next time
            runHadithPick(poem.hBook, 0);
        }));
    }

    /** Records (or reuses) the whole hadith in one take, checks it by ear, plays it and lists any doubtful word. */
    private void hadithListen(TextView st, LinearLayout results, boolean again, boolean unused) {
        if (hadithWorking) return;
        hadithWorking = true;
        final Poem p = poem;
        results.removeAllViews();
        ex.submit(() -> {
            try {
                Hadith.Take t = Hadith.record(this, p.hText, again, s -> ui.post(() -> st.setText(s + "…")));
                Tts.Pcm all = t.pcm;
                ui.post(() -> {
                    hadithWorking = false;
                    if (!screen.equals("hadith-review") || poem != p) return;
                    play(all);
                    double sec = all.s.length / (double) all.rate + 1.6;
                    String len = "  ·  about " + (int) Math.round(sec) + " s" + (sec > Hadith.MAX_SECONDS ? " — too long for a Short, pick another" : "");
                    st.setText("");
                    if (t.issues == null) {
                        results.addView(status(AMBER, "Playing. It couldn't be checked by ear — listen carefully." + len));
                    } else if (t.issues.isEmpty()) {
                        results.addView(status(GREEN, "Checked: every word matches the tashkeel." + len));
                    } else {
                        st.setText("Gemini still heard a doubt after 3 takes. Listen to these words; checks can be over-strict, "
                                + "so trust your ear." + len);
                        for (String x : t.issues) results.addView(status(AMBER, x));
                    }
                    gap(results, 6);
                    results.addView(btn("▶  Play again", false, v -> play(all)));
                    gap(results, 6);
                    results.addView(btn("Record it again", false, v -> hadithListen(st, results, true, false)));
                });
            } catch (Exception e) {
                ui.post(() -> { hadithWorking = false; st.setText(""); error(e); });
            }
        });
    }

    private void runCheck(Poem p) {
        showBusy("Checking the poem: tashkeel, poet, copyright, ad-safety, meaning…");
        ex.submit(() -> {
            try {
                Ai.prepare(this, p);
                ui.post(() -> { poem = p; showReview(); });
            } catch (Exception e) {
                ui.post(() -> { if (poem != null && poem.checked) showReview(); else showCompose(); error(e); });
            }
        });
    }

    private void showReview() {
        screen = "review";
        LinearLayout col = page("Review", false);
        int cutoff = Calendar.getInstance().get(Calendar.YEAR) - 71;
        boolean blocked = false;

        // ---------- safety
        LinearLayout safe = card();
        safe.addView(label("Earning protection", 17, GOLD));
        gap(safe, 6);
        if (poem.deathYear == null) {
            safe.addView(status(AMBER, "Copyright: the poet's death year is unknown. Only use it if you are sure the poet died before " + cutoff + "."));
        } else if (poem.deathYear > cutoff) {
            blocked = true;
            safe.addView(status(RED, "Copyright: BLOCKED. " + (poem.deathYear >= 9999 ? "The poet is alive" : "The poet died in " + poem.deathYear)
                    + " — the poem is still under copyright. It can get claims and stop monetization. Choose a classical poem."));
        } else {
            safe.addView(status(GREEN, "Copyright: public domain (poet died in " + poem.deathYear + ")."));
        }
        if (poem.adSafe) safe.addView(status(GREEN, "Advertiser-friendly: yes."));
        else {
            blocked = true;
            safe.addView(status(RED, "Advertiser-friendly: NO — " + (poem.adIssue.isEmpty() ? "the content would get limited ads." : poem.adIssue)
                    + " Remove those verses below and press Re-check."));
        }
        long last = Generator.lastMade(this, poem.id());
        if (last > 0)
            safe.addView(status(AMBER, "You already made a video of this poem on " + date(last)
                    + ". Uploading the same poem again looks repetitive — pick a different one if you can."));
        int today = Generator.madeToday(this);
        if (today >= 2)
            safe.addView(status(AMBER, "You've made " + today + " different Shorts today. 1–2 a day keeps the channel looking hand-made, not mass-produced."));
        if (poem.verified == 1)
            safe.addView(status(GREEN, "Real verses: copied word for word from the poetry library Qafiyah (qafiyah.com) — nothing written by AI."));
        else if (poem.verified == 0)
            safe.addView(status(AMBER, "Couldn't confirm the exact wording online. Check the verses against Diwan before publishing — or press Find a poem again."));
        if (poem.tashkeelKept > 0)
            safe.addView(status(AMBER, "In " + poem.tashkeelKept + " place(s) the AI tried to change a word, so your original text was kept there. Add the harakat yourself if you can."));
        safe.addView(status(GREEN, "Originality: every Short ends with the spoken meaning, and gets a new look and new background sound."));
        if (poem.deathYear == null) {
            confirmPd = new CheckBox(this);
            confirmPd.setText("I'm sure this poet died more than 70 years ago");
            confirmPd.setTextColor(TXT);
            safe.addView(confirmPd);
        } else confirmPd = null;
        col.addView(safe);

        // ---------- verses
        col.addView(label("Verses (with tashkeel — edit if needed)", 15, GOLD));
        gap(col, 6);
        verseFields.clear();
        for (int i = 0; i < poem.verses.size(); i++) {
            Poem.Verse v = poem.verses.get(i);
            LinearLayout cv = card();
            EditText a = field("الشطر الأول", true, 1);
            a.setText(v.a);
            EditText bF = field("الشطر الثاني", true, 1);
            bF.setText(v.b);
            cv.addView(a);
            gap(cv, 6);
            cv.addView(bF);
            final int idx = i;
            TextView rm = label("Remove this verse", 13, RED);
            rm.setPadding(0, dp(8), 0, 0);
            rm.setOnClickListener(x -> {
                collect();
                if (poem.verses.size() <= 1) { toast("At least one verse is needed."); return; }
                poem.verses.remove(idx);
                showReview();
            });
            cv.addView(rm);
            verseFields.add(new EditText[]{a, bF});
            col.addView(cv);
        }

        // ---------- spoken parts + captions
        LinearLayout sp = card();
        sp.addView(label("Poet", 13, MUTE));
        sp.addView(label(poem.poet.isEmpty() ? "(unknown)" : poem.poet + (poem.era.isEmpty() ? "" : "  ·  " + poem.era), 18, TXT, arabic));
        gap(sp, 10);
        sp.addView(label("Meaning — spoken and shown. This is what makes each Short original (required).", 13, MUTE));
        meaningF = field("شرح المعنى", true, 3);
        meaningF.setText(poem.meaning);
        sp.addView(meaningF);
        col.addView(sp);

        LinearLayout cap = card();
        cap.addView(label("YouTube title", 13, MUTE));
        titleF = field("العنوان", true, 1);
        titleF.setText(poem.title);
        cap.addView(titleF);
        gap(cap, 8);
        cap.addView(label("Description", 13, MUTE));
        descF = field("الوصف", true, 3);
        descF.setText(poem.description);
        cap.addView(descF);
        gap(cap, 8);
        cap.addView(label("Hashtags (3–5, separated by spaces)", 13, MUTE));
        tagsF = field("شعر_عربي", true, 1);
        tagsF.setText(TextUtils.join(" ", poem.tags));
        cap.addView(tagsF);
        col.addView(cap);

        gap(col, 6);
        final boolean isBlocked = blocked;
        Button go = btn(isBlocked ? "Blocked — fix the red items" : "Make the video", true, v -> {
            collect();
            if (isBlocked) { toast("Fix the red items first (or choose another poem)."); return; }
            if (confirmPd != null && !confirmPd.isChecked()) { toast("Confirm the poet died over 70 years ago, or choose another poem."); return; }
            if (poem.wordCount(poem.meaning) < 8) { toast("Write the meaning (at least 8 words) — it keeps the channel monetizable."); return; }
            if (poem.title.trim().isEmpty()) { toast("Add a title."); return; }
            startGenerate();
        });
        if (isBlocked) go.setAlpha(0.5f);
        col.addView(go);
        gap(col, 10);
        col.addView(btn("Re-check after edits", false, v -> { collect(); runCheck(poem); }));
    }

    private void collect() {
        if (poem == null) return;
        for (int i = 0; i < verseFields.size() && i < poem.verses.size(); i++) {
            poem.verses.get(i).a = verseFields.get(i)[0].getText().toString().trim();
            poem.verses.get(i).b = verseFields.get(i)[1].getText().toString().trim();
        }
        List<Poem.Verse> keep = new ArrayList<>();
        for (Poem.Verse v : poem.verses) if (!v.a.isEmpty() || !v.b.isEmpty()) {
            if (v.a.isEmpty()) { v.a = v.b; v.b = ""; }
            keep.add(v);
        }
        poem.verses = keep;
        if (meaningF != null) poem.meaning = meaningF.getText().toString().trim();
        if (titleF != null) poem.title = titleF.getText().toString().trim();
        if (descF != null) poem.description = descF.getText().toString().trim();
        if (tagsF != null) {
            List<String> t = new ArrayList<>();
            for (String s : tagsF.getText().toString().split("[\\s,،]+")) {
                s = s.replace("#", "").trim();
                if (!s.isEmpty() && t.size() < 5) t.add(s);
            }
            poem.tags = t;
        }
    }

    private void startGenerate() { startGenerate(false); }

    private void startGenerate(boolean newTake) {
        screen = "progress";
        LinearLayout col = page("Making your Short", false);
        ImageView preview = new ImageView(this);
        preview.setBackgroundColor(CARD);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(216), dp(384));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(preview, lp);
        gap(col, 16);
        TextView st = label("Starting…", 15, TXT);
        st.setGravity(Gravity.CENTER);
        col.addView(st);
        gap(col, 10);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(10)));
        gap(col, 8);
        col.addView(label("Keep Bayt open while it works. The voice is cached, so a second look of the same poem costs nothing.", 13, MUTE));
        gap(col, 16);
        col.addView(btn("Cancel", false, v -> { if (gen != null) gen.cancelled = true; }));

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final Generator g = new Generator(this, poem, (text, p, pv) -> ui.post(() -> {
            st.setText(text);
            bar.setProgress((int) (p * 1000));
            if (pv != null) preview.setImageBitmap(pv);
        }));
        g.newTake = newTake;
        gen = g;
        ex.submit(() -> {
            try {
                Generator.Result r = g.run();
                ui.post(() -> { done(); showResult(r.uri, r.title, r.description, r.seconds, false); });
            } catch (InterruptedException e) {
                ui.post(() -> { done(); toast("Cancelled."); back(); });
            } catch (Throwable e) {
                ui.post(() -> { done(); back(); error(e); });
            }
        });
    }

    /** Where to return after a cancelled or failed video. */
    private void back() {
        if (poem != null && poem.story) showStoryReview();
        else if (poem != null && poem.quote) showCompose();
        else if (poem != null && poem.hadith) showHadithReview();
        else if (poem != null && poem.isQuran()) showCompose();
        else showReview();
    }

    private void done() {
        gen = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showResult(Uri uri, String title, String desc, double sec, boolean fromHistory) {
        screen = fromHistory ? "result-history" : "result";
        LinearLayout col = page(sec > 180 ? (fromHistory ? "Saved video" : "Your video") : (fromHistory ? "Saved Short" : "Your Short"), false);
        FrameLayout box = new FrameLayout(this);
        VideoView vv = new VideoView(this);
        box.addView(vv, new FrameLayout.LayoutParams(-1, -1));
        boolean wideVideo = sec > 180;   // over 3 minutes = normal landscape YouTube video
        LinearLayout.LayoutParams lp = wideVideo ? new LinearLayout.LayoutParams(-1, dp(200))
                : new LinearLayout.LayoutParams(dp(243), dp(432));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(box, lp);
        boolean exists = videoExists(uri);
        if (exists) {
            vv.setVideoURI(uri);
            vv.setOnPreparedListener(mp -> {
                // landscape video (whole surah / over 3 minutes): show it full width at 16:9
                if (mp.getVideoWidth() > mp.getVideoHeight()) {
                    LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, (col.getWidth() > 0 ? col.getWidth() : dp(340)) * 9 / 16);
                    box.setLayoutParams(wl);
                }
                mp.setLooping(true);
                vv.start();
            });
            vv.setOnErrorListener((mp, w, e) -> { toast("Preview can't play here — the file is in Movies/Bayt."); return true; });
        }
        gap(col, 10);
        TextView info = label(exists ? "Saved in Movies/Bayt  ·  " + (int) Math.round(sec) + " seconds"
                : "The video file was deleted from the tablet — use “Make it again” below.", 13, exists ? MUTE : AMBER);
        info.setGravity(Gravity.CENTER);
        col.addView(info);
        gap(col, 14);

        if (exists) {
            col.addView(btn("Share video", true, v -> shareVideo(uri, title, desc)));
            gap(col, 8);
        }
        LinearLayout r1 = row();
        r1.addView(weight(btn("Copy title", false, v -> copy("Title", title))));
        gapH(r1, 8);
        r1.addView(weight(btn("Copy description", false, v -> copy("Description", desc))));
        col.addView(r1);
        gap(col, 8);
        col.addView(btn("Share title + description to an app", false, v -> shareText(title, desc)));
        gap(col, 8);

        LinearLayout cap = card();
        cap.addView(label("Title", 13, MUTE));
        cap.addView(label(title, 18, TXT, arabic));
        gap(cap, 8);
        cap.addView(label("Description", 13, MUTE));
        TextView d = label(desc, 16, TXT, arabic);
        d.setTextIsSelectable(true);
        cap.addView(d);
        col.addView(cap);

        if (poem != null && poem.checked && !poem.verses.isEmpty()) {
            col.addView(btn(poem.quote ? "Another look (new font and colours)" : fromHistory ? "Make it again (new look)" : "Another look (same voice, free)",
                    false, v -> startGenerate()));
            if ((!poem.isQuran() || poem.hadith) && !poem.quote) {
                gap(col, 8);
                col.addView(btn("Don't like how it's read? Record the voice again", false, v -> startGenerate(true)));
            }
            if (poem.bgSeed != 0 && !poem.isQuran() && !poem.hadith && !poem.story) {
                gap(col, 8);
                String keptSeed = Prefs.s(this, Prefs.P_BG_LOCK, "");
                boolean kept = keptSeed.equals(String.valueOf(poem.bgSeed));
                final long seed = poem.bgSeed;
                col.addView(btn(kept ? "🔓  Unlock the background (a new scene every poem)" : "🔒  Keep this background for every poem", !kept, v -> {
                    Prefs.put(this, Prefs.P_BG_LOCK, kept ? "" : String.valueOf(seed));
                    if (!kept) Prefs.put(this, Prefs.P_BG, "scene");
                    toast(kept ? "Unlocked — every poem gets a new scene." : "Kept — every poem will use this scene.");
                    showResult(uri, title, desc, sec, fromHistory);
                }));
            }
            gap(col, 8);
            if (fromHistory && !poem.quote && (poem.hadith || poem.story || !poem.isQuran())) {
                col.addView(btn(poem.story ? "Edit the story and captions" : poem.hadith ? "Listen again and edit the captions" : "Edit the poem and captions", false,
                        v -> { if (poem.story) showStoryReview(); else if (poem.hadith) showHadithReview(); else showReview(); }));
                gap(col, 8);
            }
        }
        col.addView(btn("History", false, v -> showLibrary(kindOf(poem))));
        gap(col, 8);
        col.addView(btn("New poem", false, v -> {
            poem = null;
            Prefs.put(this, Prefs.DRAFT, "");
            Prefs.put(this, Prefs.DRAFT_POET, "");
            showCompose();
        }));
        if (!fromHistory && (poem == null || !poem.isQuran()) && (poem == null || !poem.hadith)) {
            gap(col, 14);
            LinearLayout tips = card();
            tips.addView(label("Before you upload", 15, GOLD));
            tips.addView(label("• Use the title and description as they are. Don't add unrelated or trending hashtags.\n"
                    + "• Upload one version of each poem only.\n"
                    + "• Post 1–2 Shorts a day, at steady times, not in bursts.\n"
                    + "• Reply to comments about the poem; it builds a real audience.", 14, TXT));
            col.addView(tips);
        }
    }

    private void showLibrary() {
        showLibrary(Prefs.s(this, Prefs.MODE, "poetry"));
    }

    private static String entryKind(JSONObject e) {
        JSONObject pj = e.optJSONObject("poem");
        if (pj == null) return "poetry";
        if (pj.optBoolean("sty", false) || pj.optBoolean("qt", false)) return "stories";
        if (pj.optBoolean("hd", false)) return "hadith";
        if (pj.optBoolean("tf", false)) return "tafsir";
        return pj.optInt("qs", 0) > 0 ? "quran" : "poetry";
    }

    private void showLibrary(String kind) {
        screen = "library";
        libraryKind = kind;
        LinearLayout col = page("History", false);
        col.addView(kindTabs(kind, this::showLibrary));
        gap(col, 12);
        JSONArray h = Generator.history(this);
        int shown = 0;
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e != null && entryKind(e).equals(kind)) shown++;
        }
        if (shown == 0) col.addView(label(kind.equals("quran") ? "No Quran videos yet." : kind.equals("hadith") ? "No hadith videos yet." : kind.equals("stories") ? "No story videos yet."
                : "No poetry videos yet. Every Short you make is kept here with its title and description.", 15, MUTE));
        else col.addView(label(shown + (shown == 1 ? " video" : " videos"), 13, MUTE));
        gap(col, 6);
        for (int i = h.length() - 1; i >= 0; i--) {
            JSONObject e = h.optJSONObject(i);
            if (e == null || !entryKind(e).equals(kind)) continue;
            final long when = e.optLong("t");
            final Uri u = Uri.parse(e.optString("uri"));
            final String t = e.optString("title"), d = e.optString("desc");
            final double sec = e.optDouble("sec", 0);
            final JSONObject pj = e.optJSONObject("poem");

            LinearLayout cv = card();
            LinearLayout top = row();
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable tb = new GradientDrawable();
            tb.setCornerRadius(dp(10));
            tb.setColor(FIELD);
            thumb.setBackground(tb);
            thumb.setClipToOutline(true);
            top.addView(thumb, new LinearLayout.LayoutParams(dp(72), dp(128)));
            gapH(top, 12);
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(label(t.isEmpty() ? "(no title)" : t, 17, TXT, arabic));
            txt.addView(label(date(when) + (e.optString("poet").isEmpty() ? "" : "  ·  " + e.optString("poet")), 13, MUTE));
            TextView dd = label(d, 14, MUTE, arabic);
            dd.setMaxLines(3);
            dd.setEllipsize(TextUtils.TruncateAt.END);
            txt.addView(dd);
            top.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            cv.addView(top);
            gap(cv, 10);

            LinearLayout b1 = row();
            b1.addView(weight(small("Open", v -> {
                poem = pj == null ? null : Poem.fromJson(pj);
                showResult(u, t, d, sec, true);
            })));
            gapH(b1, 6);
            b1.addView(weight(small("Share video", v -> {
                if (videoExists(u)) shareVideo(u, t, d); else toast("That video file was deleted — open it and choose “Make it again”.");
            })));
            gapH(b1, 6);
            b1.addView(weight(small("Share text", v -> shareText(t, d))));
            gapH(b1, 6);
            b1.addView(weight(small("Remove", v -> new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setTitle("Remove from history?")
                    .setMessage("The video stays in Movies/Bayt unless you also delete it.")
                    .setPositiveButton("Remove", (x, y) -> { Generator.removeHistory(this, when); showLibrary(libraryKind); })
                    .setNeutralButton("Remove + delete video", (x, y) -> {
                        try { getContentResolver().delete(u, null, null); } catch (Exception ignored) { }
                        Generator.removeHistory(this, when);
                        showLibrary(libraryKind);
                    })
                    .setNegativeButton("Cancel", null)
                    .show())));
            cv.addView(b1);
            col.addView(cv);

            ex.submit(() -> {
                try {
                    Bitmap bm = getContentResolver().loadThumbnail(u, new android.util.Size(216, 384), null);
                    ui.post(() -> thumb.setImageBitmap(bm));
                } catch (Exception ignored) { }
            });
        }
    }

    private boolean videoExists(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.MediaStore.MediaColumns._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private void shareVideo(Uri uri, String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("video/mp4");
        s.putExtra(Intent.EXTRA_STREAM, uri);
        s.putExtra(Intent.EXTRA_TITLE, title);
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TEXT, desc);
        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "Share the Short"));
    }

    private void shareText(String title, String desc) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, title);
        s.putExtra(Intent.EXTRA_TEXT, title + "\n\n" + desc);
        startActivity(Intent.createChooser(s, "Share title and description"));
    }

    private Button small(String s, View.OnClickListener l) {
        Button b = btn(s, false, l);
        b.setTextSize(13);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        return b;
    }

    private void showSettings() {
        screen = "settings";
        LinearLayout col = page("Settings", false);

        LinearLayout v1 = card();
        v1.addView(label("Voice", 17, GOLD));
        RadioGroup eng = new RadioGroup(this);
        RadioButton gem = radio("Gemini — most natural Arabic recitation (recommended)");
        RadioButton az = radio("Azure — reliable, 0.5M characters free every month");
        eng.addView(gem);
        eng.addView(az);
        if (Prefs.s(this, Prefs.ENGINE).equals("azure")) az.setChecked(true); else gem.setChecked(true);
        v1.addView(eng);
        gap(v1, 10);
        v1.addView(label("Recitation speed", 13, MUTE));
        final String[] speeds = {"1.0", "1.1", "1.15", "1.2", "1.25", "1.3"};
        final String[] speedNames = {"Normal (as recorded)", "A little faster (1.1×)", "Faster (1.15×) — recommended",
                "Brisk (1.2×)", "Quick (1.25×)", "Very quick (1.3×)"};
        Spinner speed = spinner(speedNames, "");
        int si = Arrays.asList(speeds).indexOf(Prefs.s(this, Prefs.SPEED));
        speed.setSelection(si >= 0 ? si : 2);
        v1.addView(speed);
        v1.addView(label("The voice keeps its natural pitch. Changing speed is free — saved recordings are reused.", 12, MUTE));
        gap(v1, 8);
        CheckBox silentCb = new CheckBox(this);
        silentCb.setText("Poetry without a voice (text + background sound only)");
        silentCb.setTextColor(TXT);
        silentCb.setChecked(Prefs.s(this, Prefs.SILENT, "no").equals("yes"));
        v1.addView(silentCb);
        v1.addView(label("Off by default. When on, each verse and the meaning stay on screen long enough to read, and no voice tokens are used.", 12, MUTE));
        CheckBox oneTakeCb = new CheckBox(this);
        oneTakeCb.setText("Recite the whole poem in one take");
        oneTakeCb.setTextColor(TXT);
        oneTakeCb.setChecked(!Prefs.s(this, Prefs.ONE_TAKE, "yes").equals("no"));
        v1.addView(oneTakeCb);
        v1.addView(label("On by default: one continuous reading, no breaks between verses. Turn off to record verse by verse.", 12, MUTE));
        col.addView(v1);

        LinearLayout g = card();
        g.addView(label("Gemini", 17, GOLD));
        g.addView(label("Needed for checking poems (copyright, tashkeel, meaning) even if you use Azure for the voice. "
                + "Get a key at aistudio.google.com → Get API key.", 13, MUTE));
        gap(g, 6);
        EditText gKey = plain("Gemini API key", Prefs.s(this, Prefs.GEM_KEY));
        g.addView(gKey);
        gap(g, 6);
        g.addView(label("Voice", 13, MUTE));
        Spinner gVoice = spinner(Prefs.GEMINI_VOICES, Prefs.s(this, Prefs.GEM_VOICE));
        g.addView(gVoice);

        g.addView(label("Recitation style (how the verses are read)", 13, MUTE));
        EditText gStyle = plain("", Prefs.s(this, Prefs.GEM_POETRY_STYLE));
        gStyle.setMinLines(3);
        g.addView(gStyle);
        gap(g, 6);
        g.addView(label("Voice model", 13, MUTE));
        EditText gModel = plain("", Prefs.s(this, Prefs.GEM_TTS_MODEL));
        g.addView(gModel);
        gap(g, 6);
        g.addView(label("Checking model", 13, MUTE));
        EditText gText = plain("", Prefs.s(this, Prefs.GEM_TEXT_MODEL));
        g.addView(gText);
        col.addView(g);

        LinearLayout a = card();
        a.addView(label("Azure (optional)", 17, GOLD));
        a.addView(label("portal.azure.com → create a Speech resource (Free F0) → Keys and Endpoint.", 13, MUTE));
        gap(a, 6);
        EditText aKey = plain("Azure Speech key", Prefs.s(this, Prefs.AZ_KEY));
        a.addView(aKey);
        gap(a, 6);
        EditText aReg = plain("Region (e.g. uaenorth)", Prefs.s(this, Prefs.AZ_REGION));
        a.addView(aReg);
        gap(a, 6);
        Spinner aVoice = spinner(Prefs.AZURE_VOICES, Prefs.s(this, Prefs.AZ_VOICE));
        a.addView(aVoice);
        col.addView(a);

        LinearLayout ch = card();
        ch.addView(label("Channel", 17, GOLD));
        EditText handle = plain("Channel handle shown on the video, e.g. @bayt_poetry", Prefs.s(this, Prefs.HANDLE));
        ch.addView(handle);
        gap(ch, 8);
        EditText qHandle = plain("Quran channel handle (shown on Quran videos)", Prefs.s(this, Prefs.Q_HANDLE));
        ch.addView(qHandle);
        gap(ch, 8);
        EditText tHandle = plain("Hadith channel handle (shown on hadith videos)", Prefs.s(this, Prefs.H_HANDLE));
        ch.addView(tHandle);
        gap(ch, 8);
        EditText sHandle = plain("Stories channel handle (shown on story videos)", Prefs.s(this, Prefs.S_HANDLE));
        ch.addView(sHandle);
        gap(ch, 8);
        ch.addView(label("Optional: a Pexels key adds more nature photos for Quran videos (they work without it).", 13, MUTE));
        EditText pexels = plain("Pexels API key (optional)", Prefs.s(this, Prefs.PEXELS_KEY));
        ch.addView(pexels);
        gap(ch, 8);
        ch.addView(label("Background sound (made fresh for each video — never copyrighted music)", 13, MUTE));
        RadioGroup amb = new RadioGroup(this);
        RadioButton aDrone = radio("Warm drone"), aWind = radio("Soft wind"), aNone = radio("Voice only");
        amb.addView(aDrone);
        amb.addView(aWind);
        amb.addView(aNone);
        String am = Prefs.s(this, Prefs.AMBIENCE);
        if (am.equals("wind")) aWind.setChecked(true); else if (am.equals("none")) aNone.setChecked(true); else aDrone.setChecked(true);
        ch.addView(amb);
        col.addView(ch);

        Runnable save = () -> {
            Prefs.put(this, Prefs.ENGINE, az.isChecked() ? "azure" : "gemini");
            Prefs.put(this, Prefs.SILENT, silentCb.isChecked() ? "yes" : "no");
            Prefs.put(this, Prefs.ONE_TAKE, oneTakeCb.isChecked() ? "yes" : "no");
            Prefs.put(this, Prefs.SPEED, speeds[Math.max(0, speed.getSelectedItemPosition())]);
            Prefs.put(this, Prefs.GEM_KEY, gKey.getText().toString());
            Prefs.put(this, Prefs.GEM_VOICE, (String) gVoice.getSelectedItem());
            Prefs.put(this, Prefs.GEM_POETRY_STYLE, gStyle.getText().toString());
            Prefs.put(this, Prefs.GEM_TTS_MODEL, gModel.getText().toString());
            Prefs.put(this, Prefs.GEM_TEXT_MODEL, gText.getText().toString());
            Prefs.put(this, Prefs.AZ_KEY, aKey.getText().toString());
            Prefs.put(this, Prefs.AZ_REGION, aReg.getText().toString());
            Prefs.put(this, Prefs.AZ_VOICE, (String) aVoice.getSelectedItem());
            Prefs.put(this, Prefs.HANDLE, handle.getText().toString());
            Prefs.put(this, Prefs.Q_HANDLE, qHandle.getText().toString());
            Prefs.put(this, Prefs.H_HANDLE, tHandle.getText().toString());
            Prefs.put(this, Prefs.S_HANDLE, sHandle.getText().toString());
            Prefs.put(this, Prefs.PEXELS_KEY, pexels.getText().toString());
            Prefs.put(this, Prefs.AMBIENCE, aWind.isChecked() ? "wind" : aNone.isChecked() ? "none" : "drone");
        };

        col.addView(btn("Test the voice", false, v -> {
            save.run();
            toast("Reciting a test verse…");
            ex.submit(() -> {
                try {
                    Tts.Pcm raw = Tts.speak(this, "قِفا نَبْكِ مِنْ ذِكْرى حَبيبٍ وَمَنْزِلِ", "بِسِقْطِ اللِّوى بَيْنَ الدَّخولِ فَحَوْمَلِ", true);
                    float[] f = AudioTools.stretch(AudioTools.trim(AudioTools.toFloat(raw)), Prefs.speed(this));
                    short[] sh = new short[f.length];
                    for (int i = 0; i < f.length; i++) sh[i] = (short) Math.max(-32767, Math.min(32767, f[i] * 32767));
                    Tts.Pcm p = new Tts.Pcm(sh, AudioTools.SR);
                    ui.post(() -> play(p));
                } catch (Exception e) {
                    ui.post(() -> error(e));
                }
            });
        }));
        gap(col, 8);
        col.addView(btn("Save", true, v -> { save.run(); toast("Saved"); showCompose(); }));
    }

    private void showBusy(String msg) {
        screen = "progress";
        LinearLayout col = page("Bayt", false);
        gap(col, 40);
        ProgressBar pb = new ProgressBar(this);
        col.addView(pb);
        gap(col, 16);
        TextView t = label(msg, 15, TXT);
        t.setGravity(Gravity.CENTER);
        col.addView(t);
        gap(col, 10);
        TextView live = label("", 13, MUTE);
        live.setGravity(Gravity.CENTER);
        col.addView(live);
        final long started = System.currentTimeMillis();
        Gem.step = "";
        ui.post(new Runnable() {
            @Override public void run() {
                if (live.getParent() == null || !screen.equals("progress")) return;   // screen changed: stop ticking
                long s = (System.currentTimeMillis() - started) / 1000;
                String st = Gem.step;
                live.setText((st.isEmpty() ? "Working" : st) + "  ·  " + s + " s");
                ui.postDelayed(this, 1000);
            }
        });
    }

    // ================================================================== helpers

    private void play(Tts.Pcm p) {
        if (player != null) { player.release(); player = null; }
        player = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(p.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(Math.max(2, p.s.length * 2))
                .build();
        player.write(p.s, 0, p.s.length);
        player.play();
    }

    private View engineLine() {
        String eng = Prefs.s(this, Prefs.ENGINE);
        boolean gKey = !Prefs.s(this, Prefs.GEM_KEY).isEmpty();
        boolean aKey = !Prefs.s(this, Prefs.AZ_KEY).isEmpty();
        String txt;
        int color = MUTE;
        if (!gKey) { txt = "No Gemini key yet — open Settings (⚙) to add it."; color = AMBER; }
        else if (eng.equals("azure") && !aKey) { txt = "Voice: Azure, but no Azure key yet — open Settings."; color = AMBER; }
        else txt = "Voice: " + (eng.equals("azure") ? "Azure · " + Prefs.s(this, Prefs.AZ_VOICE) : "Gemini · " + Prefs.s(this, Prefs.GEM_VOICE));
        return label(txt, 13, color);
    }

    private ScrollView curScroll;
    private String curKey = "";

    private LinearLayout page(String title, boolean settingsButton) {
        // refreshing the same screen (next photo, a choice…) keeps the scroll position instead of jumping to the top
        String key = screen + "|" + title + "|" + Prefs.s(this, Prefs.MODE, "");
        final int keepY = curScroll != null && curKey.equals(key) ? curScroll.getScrollY() : 0;
        curKey = key;
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        curScroll = sv;
        sv.setFillViewport(true);
        if (keepY > 0) sv.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            int tries = 0;
            @Override public void onGlobalLayout() {
                if (sv.getChildAt(0) != null && sv.getChildAt(0).getHeight() > 0) {
                    sv.scrollTo(0, keepY);
                    if (++tries >= 2) sv.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                }
            }
        });
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(32));
        int maxW = Math.min(getResources().getDisplayMetrics().widthPixels, dp(640));
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        sv.addView(outer);
        root.addView(sv);

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (!title.startsWith("Bayt") || !settingsButton) {
            if (!screen.equals("compose") && !screen.equals("progress")) {
                TextView back = label("‹", 30, GOLD);
                back.setPadding(0, 0, dp(14), dp(4));
                back.setOnClickListener(v -> onBackPressed());
                head.addView(back);
            }
        }
        TextView t = label(title, 24, GOLD);
        t.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (settingsButton) {
            TextView gear = label("⚙", 26, GOLD);
            gear.setPadding(dp(12), 0, 0, 0);
            gear.setOnClickListener(v -> showSettings());
            head.addView(gear);
        }
        col.addView(head);
        gap(col, 12);
        return col;
    }

    private TextView label(String s, float sp, int color) { return label(s, sp, color, null); }

    private TextView label(String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (tf != null) t.setTypeface(tf);
        return t;
    }

    private TextView status(int color, String s) {
        TextView t = label("●  " + s, 14, TXT);
        t.setPadding(0, dp(4), 0, dp(4));
        android.text.SpannableString ss = new android.text.SpannableString(t.getText());
        ss.setSpan(new android.text.style.ForegroundColorSpan(color), 0, 1, 0);
        t.setText(ss);
        return t;
    }

    private Button btn(String s, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(primary ? BG : GOLD);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(14));
        d.setColor(primary ? GOLD : CARD);
        if (!primary) d.setStroke(dp(1), 0x55C9A45C);
        b.setBackground(d);
        b.setStateListAnimator(null);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private EditText field(String hint, boolean rtl, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTE);
        e.setTextColor(TXT);
        e.setTextSize(rtl ? 21 : 15);
        e.setMinLines(lines);
        if (lines > 1) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setGravity(Gravity.TOP | (rtl ? Gravity.RIGHT : Gravity.LEFT));
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setGravity(Gravity.CENTER_VERTICAL | (rtl ? Gravity.RIGHT : Gravity.LEFT));
        }
        if (rtl) {
            e.setTextDirection(View.TEXT_DIRECTION_RTL);
            e.setTypeface(arabic);
        }
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        d.setColor(FIELD);
        e.setBackground(d);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private EditText plain(String hint, String value) {
        EditText e = field(hint, false, 1);
        e.setText(value);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        return e;
    }

    private Spinner spinner(String[] items, String sel) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        int i = Arrays.asList(items).indexOf(sel);
        if (i >= 0) s.setSelection(i);
        return s;
    }

    private RadioButton radio(String s) {
        RadioButton r = new RadioButton(this);
        r.setText(s);
        r.setTextColor(TXT);
        r.setId(View.generateViewId());
        return r;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        d.setColor(CARD);
        l.setBackground(d);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        l.setLayoutParams(lp);
        return l;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private View weight(View v) {
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return v;
    }

    private void gap(ViewGroup g, int dp) {
        View v = new View(this);
        g.addView(v, new LinearLayout.LayoutParams(1, dp(dp)));
    }

    private void gapH(ViewGroup g, int dp) {
        View v = new View(this);
        g.addView(v, new LinearLayout.LayoutParams(dp(dp), 1));
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast(label + " copied");
    }

    private void error(Throwable e) {
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        String title = "Something went wrong";
        if (e instanceof Net.HttpError) {
            int code = ((Net.HttpError) e).code;
            if (code == 503 || code == 500 || code == 502 || code == 504) {
                title = "Google's AI is busy right now";
                msg = "This isn't a problem with your poem or your key — Google's servers are overloaded for a moment. "
                    + "Bayt already retried several times and tried other models. Wait a minute or two, then press the button again.";
            } else if (code == 429) {
                title = "Usage limit reached";
                msg = "Your Gemini key has hit its limit for now (too many requests, or the free quota is used up). "
                    + "Wait a few minutes and try again, or check your usage at aistudio.google.com.";
            } else if (code == 401 || code == 403) {
                title = "Key not accepted";
                msg = "The API key was refused. Open Settings and paste the key again.\n\n(" + msg + ")";
            }
        } else if (e instanceof java.net.UnknownHostException) {
            title = "No internet";
            msg = "The tablet couldn't reach the internet. Check Wi-Fi and try again.";
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private static String date(long t) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new Date(t));
    }
}
