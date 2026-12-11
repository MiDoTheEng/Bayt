package app.bayt;

import java.util.ArrayList;
import java.util.List;

/** When each part is spoken and shown. */
final class Timeline {
    static final int HOOK = 0, VERSE = 1, MEANING = 2, TAFSIR = 3, STORY = 4, QUOTE = 5;

    static final class Seg {
        int type, index;
        double start, end, split;       // speech times (split = second hemistich start)
        double showStart, showEnd;      // when it is on screen
    }

    final List<Seg> segs = new ArrayList<>();
    double total;

    void finish(double total) {
        this.total = total;
        for (int i = 0; i < segs.size(); i++) {
            Seg s = segs.get(i);
            s.showStart = Math.max(0, s.start - 0.25);
            if (i + 1 < segs.size()) s.showEnd = Math.max(s.end + 0.05, segs.get(i + 1).start - 0.45);
            else s.showEnd = total - 0.15;
        }
    }
}
