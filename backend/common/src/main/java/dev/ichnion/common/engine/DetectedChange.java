package dev.ichnion.common.engine;

import java.util.List;
import java.util.Map;

/** Everything known about the difference between two versions of a page. */
public record DetectedChange(ChangeCategory category, String headline, String oldValue, String newValue,
                             List<DiffSegment> segments, List<Observation> observations,
                             Map<String, Integer> structureDelta, Relevance relevance) {
}
