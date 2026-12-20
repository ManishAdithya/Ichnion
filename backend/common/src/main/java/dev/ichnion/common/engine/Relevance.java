package dev.ichnion.common.engine;

import java.util.List;

/**
 * A heuristic ranking from 0 to 100. The parts add up to the score so it can be explained. It is not a probability.
 *
 * @param significant whether the score clears the monitor's sensitivity threshold, or a keyword matched
 */
public record Relevance(int score, int categoryPoints, int keywordPoints, int magnitudePoints, int preferencePoints,
                        List<String> matchedKeywords, double changedRatio, boolean significant) {
}
