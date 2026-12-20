package dev.ichnion.common.engine;

import java.util.List;
import java.util.regex.Pattern;

/** Layer 5. */
public final class RelevanceScorer {

    private static final int KEYWORD_POINTS = 15;
    private static final int MAX_KEYWORD_POINTS = 30;
    private static final int MAX_MAGNITUDE_POINTS = 20;
    private static final int PREFERENCE_POINTS = 10;

    public Relevance score(ChangeCategory category, List<DiffSegment> changes, int totalWords, DetectionSettings settings) {
        StringBuilder changed = new StringBuilder();
        int changedWords = 0;
        for (DiffSegment segment : changes) {
            if (segment.tokens() == null) {
                String text = segment.oldText() != null ? segment.oldText() : segment.newText();
                changed.append(text).append('\n');
                changedWords += words(text);
            } else {
                // A keyword counts if it is anywhere in an edited line, but only edited words add magnitude.
                changed.append(segment.oldText()).append('\n').append(segment.newText()).append('\n');
                changedWords += segment.tokens().stream().filter(t -> t.op() != DiffSegment.Op.EQUAL)
                        .mapToInt(t -> words(t.text())).sum();
            }
        }
        String text = changed.toString();
        List<String> matched = settings.keywords().stream().filter(k -> contains(text, k)).toList();
        double ratio = Math.min(1, changedWords / (double) Math.max(1, totalWords));

        int categoryPoints = category.weight();
        int keywordPoints = Math.min(MAX_KEYWORD_POINTS, matched.size() * KEYWORD_POINTS);
        int magnitudePoints = (int) Math.round(MAX_MAGNITUDE_POINTS * Math.sqrt(ratio));
        int preferencePoints = settings.preferredCategories().contains(category) ? PREFERENCE_POINTS : 0;
        int score = Math.min(100, categoryPoints + keywordPoints + magnitudePoints + preferencePoints);
        boolean significant = !matched.isEmpty() || score >= settings.sensitivity().minimumScore();
        return new Relevance(score, categoryPoints, keywordPoints, magnitudePoints, preferencePoints,
                matched, Math.round(ratio * 1000) / 1000.0, significant);
    }

    private static boolean contains(String text, String keyword) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(keyword) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find();
    }

    static int words(String text) {
        return text.isBlank() ? 0 : text.strip().split("\\s+").length;
    }
}
