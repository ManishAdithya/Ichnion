package dev.ichnion.common.engine;

import com.github.difflib.DiffUtils;
import com.github.difflib.algorithm.myers.MyersDiffWithLinearSpace;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.DeltaType;
import dev.ichnion.common.engine.DiffSegment.Op;
import dev.ichnion.common.engine.DiffSegment.Token;
import dev.ichnion.common.engine.DiffSegment.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Layer 3: a Myers diff over lines, with similar lines paired up and compared word by word. */
public final class DiffEngine {

    private static final double SIMILAR = 0.4;
    private static final int MAX_ALIGN_CELLS = 10_000;
    private static final int MAX_WORD_TOKENS = 1500;
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+|\\s+|[^\\p{L}\\p{N}\\s]");

    /** Every row, unchanged lines included, for the side-by-side view. */
    public List<DiffSegment> compare(List<String> before, List<String> after) {
        List<DiffSegment> rows = new ArrayList<>();
        int oldAt = 0;
        int newAt = 0;
        // Linear space: the classic variant keeps O(ND) nodes, which two unrelated large pages would exhaust.
        List<AbstractDelta<String>> deltas = DiffUtils.diff(before, after, new MyersDiffWithLinearSpace<>()).getDeltas();
        for (int d = 0; d < deltas.size(); d++) {
            int oldStart = deltas.get(d).getSource().getPosition();
            int newStart = deltas.get(d).getTarget().getPosition();
            while (oldAt < oldStart) {
                rows.add(new DiffSegment(Type.EQUAL, oldAt + 1, newAt + 1, before.get(oldAt), after.get(newAt), null));
                oldAt++;
                newAt++;
            }
            // This algorithm reports a replacement as a separate delete and insert. Join deltas that touch.
            int oldEnd = oldStart + deltas.get(d).getSource().size();
            int newEnd = newStart + deltas.get(d).getTarget().size();
            while (d + 1 < deltas.size() && deltas.get(d + 1).getSource().getPosition() == oldEnd
                    && deltas.get(d + 1).getTarget().getPosition() == newEnd) {
                d++;
                oldEnd += deltas.get(d).getSource().size();
                newEnd += deltas.get(d).getTarget().size();
            }
            align(before.subList(oldStart, oldEnd), after.subList(newStart, newEnd), oldStart, newStart, rows);
            oldAt = oldEnd;
            newAt = newEnd;
        }
        while (oldAt < before.size()) {
            rows.add(new DiffSegment(Type.EQUAL, oldAt + 1, newAt + 1, before.get(oldAt), after.get(newAt), null));
            oldAt++;
            newAt++;
        }
        return rows;
    }

    /** Only the rows that differ. */
    public List<DiffSegment> changes(List<String> before, List<String> after) {
        return compare(before, after).stream().filter(s -> s.type() != Type.EQUAL).toList();
    }

    /** Pairs removed lines with added ones, in order, choosing the pairing with the highest total similarity. */
    private static void align(List<String> removed, List<String> added, int oldAt, int newAt, List<DiffSegment> rows) {
        int n = removed.size();
        int m = added.size();
        double[][] best = new double[n + 1][m + 1];
        double[][] score = new double[n][m];
        boolean aligned = n > 0 && m > 0 && (long) n * m <= MAX_ALIGN_CELLS;
        if (aligned) {
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    score[i][j] = similarity(removed.get(i), added.get(j));
                    double pair = score[i][j] >= SIMILAR ? score[i][j] + best[i + 1][j + 1] : 0;
                    best[i][j] = Math.max(pair, Math.max(best[i + 1][j], best[i][j + 1]));
                }
            }
        }
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            boolean paired = aligned && i < n && j < m && score[i][j] >= SIMILAR
                    && best[i][j] == score[i][j] + best[i + 1][j + 1];
            if (paired) {
                rows.add(new DiffSegment(Type.MODIFIED, oldAt + i + 1, newAt + j + 1, removed.get(i), added.get(j),
                        words(removed.get(i), added.get(j))));
                i++;
                j++;
            } else if (i < n && (j == m || !aligned || best[i][j] == best[i + 1][j])) {
                rows.add(new DiffSegment(Type.REMOVED, oldAt + i + 1, null, removed.get(i), null, null));
                i++;
            } else {
                rows.add(new DiffSegment(Type.ADDED, null, newAt + j + 1, null, added.get(j), null));
                j++;
            }
        }
    }

    static List<Token> words(String before, String after) {
        List<String> a = tokenize(before);
        List<String> b = tokenize(after);
        if (a.size() > MAX_WORD_TOKENS || b.size() > MAX_WORD_TOKENS) {
            return List.of(new Token(Op.DELETE, before), new Token(Op.INSERT, after));
        }
        List<Token> out = new ArrayList<>();
        int at = 0;
        for (AbstractDelta<String> delta : DiffUtils.diff(a, b).getDeltas()) {
            append(out, Op.EQUAL, a.subList(at, delta.getSource().getPosition()));
            if (delta.getType() != DeltaType.INSERT) {
                append(out, Op.DELETE, delta.getSource().getLines());
            }
            if (delta.getType() != DeltaType.DELETE) {
                append(out, Op.INSERT, delta.getTarget().getLines());
            }
            at = delta.getSource().getPosition() + delta.getSource().size();
        }
        append(out, Op.EQUAL, a.subList(at, a.size()));
        return out;
    }

    /** Dice coefficient over words: shared words counted twice, divided by all words. */
    static double similarity(String a, String b) {
        Map<String, Integer> counts = new HashMap<>();
        int total = 0;
        int shared = 0;
        for (String word : tokenize(a)) {
            if (!word.isBlank()) {
                counts.merge(word.toLowerCase(), 1, Integer::sum);
                total++;
            }
        }
        for (String word : tokenize(b)) {
            if (!word.isBlank()) {
                total++;
                Integer left = counts.get(word.toLowerCase());
                if (left != null && left > 0) {
                    counts.put(word.toLowerCase(), left - 1);
                    shared++;
                }
            }
        }
        return total == 0 ? 0 : 2.0 * shared / total;
    }

    private static void append(List<Token> out, Op op, List<String> tokens) {
        if (!tokens.isEmpty()) {
            out.add(new Token(op, String.join("", tokens)));
        }
    }

    private static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }
}
