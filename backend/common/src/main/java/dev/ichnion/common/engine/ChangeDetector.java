package dev.ichnion.common.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Runs layers 3 to 5 on two versions whose hashes already differ. */
public final class ChangeDetector {

    private static final int MAX_STORED_SEGMENTS = 300;
    private static final int MAX_STORED_OBSERVATIONS = 50;

    private final DiffEngine diff = new DiffEngine();
    private final JobFieldExtractor jobFields = new JobFieldExtractor();
    private final RelevanceScorer scorer = new RelevanceScorer();
    private final List<ChangeClassifier> classifiers;

    public ChangeDetector(List<ChangeClassifier> classifiers) {
        this.classifiers = List.copyOf(classifiers);
    }

    public DetectedChange detect(List<String> before, Map<String, Integer> structureBefore,
                                 ExtractedContent after, DetectionSettings settings) {
        List<DiffSegment> changes = diff.changes(before, after.lines());
        List<Observation> observations = new ArrayList<>();
        if (settings.jobFields()) {
            observations.addAll(jobFields.compare(jobFields.extract(before), jobFields.extract(after.lines())));
        }
        for (ChangeClassifier classifier : classifiers) {
            for (Observation found : classifier.classify(changes)) {
                // A job field and a general rule often read the same values. Say it once, with the more specific label.
                if (observations.stream().noneMatch(o -> found.hasValues() && sameValues(o, found))) {
                    observations.add(found);
                }
            }
        }
        // Stable sort: the weightiest category first, readable values before raw text, then page order.
        observations.sort(Comparator.<Observation>comparingInt(o -> -o.category().weight())
                .thenComparing(o -> !o.hasValues()));

        // A reordering can leave no line-level difference that a rule can speak to.
        Observation top = observations.isEmpty()
                ? new Observation(ChangeCategory.GENERAL, "Content modified", null, null, null, null, "none")
                : observations.get(0);
        int totalWords = after.lines().stream().mapToInt(RelevanceScorer::words).sum();
        Relevance relevance = scorer.score(top.category(), changes, totalWords, settings);
        return new DetectedChange(top.category(), top.label(), top.oldValue(), top.newValue(),
                changes.subList(0, Math.min(changes.size(), MAX_STORED_SEGMENTS)),
                observations.subList(0, Math.min(observations.size(), MAX_STORED_OBSERVATIONS)),
                structureDelta(structureBefore, after.structure()), relevance);
    }

    private static boolean sameValues(Observation a, Observation b) {
        return a.category() == b.category() && Objects.equals(a.oldValue(), b.oldValue())
                && Objects.equals(a.newValue(), b.newValue()) && Objects.equals(a.newSource(), b.newSource());
    }

    static Map<String, Integer> structureDelta(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> delta = new TreeMap<>(after);
        before.forEach((tag, count) -> delta.merge(tag, -count, Integer::sum));
        delta.values().removeIf(v -> v == 0);
        return delta;
    }
}
