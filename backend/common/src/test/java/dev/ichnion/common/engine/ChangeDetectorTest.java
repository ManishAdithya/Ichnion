package dev.ichnion.common.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ChangeDetectorTest {

    private final ChangeDetector detector = new ChangeDetector(List.of(new RuleBasedClassifier()));

    private static DetectionSettings settings(Sensitivity sensitivity, boolean job, String... keywords) {
        return new DetectionSettings(List.of(keywords), Set.of(), sensitivity, job);
    }

    private static ExtractedContent content(String... lines) {
        return new ExtractedContent("t", List.of(lines), Hashing.sha256(String.join("\n", lines)), Map.of(), "s", false);
    }

    private DetectedChange detect(String before, String after) {
        return detector.detect(List.of(before), Map.of(), content(after), settings(Sensitivity.MEDIUM, false));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "Applications close on January 20. | Applications close on January 25. | DEADLINE | January 20 | January 25",
        "Apply by 3rd March 2026 | Apply by 10 March 2026 | DEADLINE | 3rd March 2026 | 10 March 2026",
        "Last date: 2026-01-20 | Last date: 2026-02-01 | DEADLINE | 2026-01-20 | 2026-02-01",
        "Team plan $1,299.00 per year | Team plan $1,499.00 per year | PRICE | $1,299.00 | $1,499.00",
        "CTC ₹12 LPA | CTC ₹14 LPA | PRICE | ₹12 LPA | ₹14 LPA",
        "Blue mug: in stock | Blue mug: sold out | AVAILABILITY | in stock | sold out",
        "Applications are open | Applications are closed | AVAILABILITY | applications are open | applications are closed",
        "Open to graduates of 2025 | Open to graduates of 2026 | ELIGIBILITY | - | -",
        "Our refund policy lasts 14 days | Our refund policy lasts 30 days | POLICY | - | -",
        "Our office dog is Rex | Our office dog is Max | GENERAL | - | -",
        "We met on January 20 in Pune | We met on January 25 in Pune | GENERAL | - | -",
    })
    void classifiesChangesAndQuotesValues(String before, String after, ChangeCategory category, String oldValue, String newValue) {
        DetectedChange change = detect(before, after);
        assertThat(change.category()).isEqualTo(category);
        assertThat(change.oldValue()).isEqualTo(oldValue);
        assertThat(change.newValue()).isEqualTo(newValue);
        assertThat(change.observations().get(0).oldSource()).isEqualTo(before);
        assertThat(change.observations().get(0).newSource()).isEqualTo(after);
    }

    @Test
    void doesNotGuessWhenSeveralValuesChangeAtOnce() {
        DetectedChange change = detect("Apply from May 1 until June 1", "Apply from May 9 until June 9");
        assertThat(change.category()).isEqualTo(ChangeCategory.DEADLINE);
        assertThat(change.oldValue()).isNull();
        assertThat(change.newValue()).isNull();
    }

    @Test
    void jobWatchReadsExplicitFields() {
        DetectedChange change = detector.detect(
                List.of("Candidates must have no active backlogs.", "Minimum CGPA: 7.0", "Location: Pune"), Map.of(),
                content("Candidates may have up to two active backlogs.", "Minimum CGPA: 6.5", "Location: Pune, Chennai"),
                settings(Sensitivity.MEDIUM, true));
        assertThat(change.observations()).filteredOn(o -> o.rule().startsWith("job-field"))
                .extracting(Observation::label, Observation::oldValue, Observation::newValue)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Minimum CGPA updated", "7.0", "6.5"),
                        org.assertj.core.groups.Tuple.tuple("Backlog restriction updated", "No active backlogs", "Maximum 2 active backlogs"),
                        org.assertj.core.groups.Tuple.tuple("Hiring location updated", "Pune", "Pune, Chennai"));
        assertThat(change.category()).isEqualTo(ChangeCategory.ELIGIBILITY);
    }

    @Test
    void theSameFactIsNotReportedByTwoRules() {
        DetectedChange change = detector.detect(List.of("Apply by May 1"), Map.of(), content("Apply by May 9"),
                settings(Sensitivity.MEDIUM, true));
        assertThat(change.observations()).singleElement()
                .extracting(Observation::label).isEqualTo("Application deadline updated");
    }

    @Test
    void jobWatchLeavesConflictingFieldsUninterpreted() {
        JobFieldExtractor extractor = new JobFieldExtractor();
        Map<JobField, ExtractedField> conflicting = extractor.extract(
                List.of("CGPA of 7.0 for engineers", "CGPA of 6.0 for designers"));
        assertThat(conflicting.get(JobField.MIN_CGPA).certain()).isFalse();
        assertThat(extractor.compare(conflicting, extractor.extract(List.of("CGPA of 8.0")))).isEmpty();
    }

    @Test
    void jobWatchReadsTablesHeadingsAndYears() {
        Map<JobField, ExtractedField> fields = new JobFieldExtractor().extract(List.of(
                "Job Location | Bengaluru", "Required Skills", "Java, SQL", "Batch of 2026 and 2025", "Apply by 5 May 2026"));
        assertThat(fields.get(JobField.LOCATION).value()).isEqualTo("Bengaluru");
        assertThat(fields.get(JobField.SKILLS).value()).isEqualTo("Java, SQL");
        assertThat(fields.get(JobField.GRADUATION_YEAR).value()).isEqualTo("2025, 2026");
        assertThat(fields.get(JobField.DEADLINE).value()).isEqualTo("5 May 2026");
    }

    @Test
    void scoreIsExplainedByItsParts() {
        Relevance relevance = new RelevanceScorer().score(ChangeCategory.DEADLINE,
                new DiffEngine().changes(List.of("Internship closes May 1"), List.of("Internship closes May 2")), 100,
                new DetectionSettings(List.of("internship", "intern"), Set.of(ChangeCategory.DEADLINE), Sensitivity.LOW, false));
        assertThat(relevance.matchedKeywords()).containsExactly("internship");
        assertThat(relevance.categoryPoints()).isEqualTo(40);
        assertThat(relevance.keywordPoints()).isEqualTo(15);
        assertThat(relevance.preferencePoints()).isEqualTo(10);
        assertThat(relevance.score()).isEqualTo(40 + 15 + 10 + relevance.magnitudePoints());
    }

    @Test
    void sensitivityDecidesWhatIsSignificantAndKeywordsOverrideIt() {
        List<DiffSegment> small = new DiffEngine().changes(List.of("Dog is Rex"), List.of("Dog is Max"));
        RelevanceScorer scorer = new RelevanceScorer();
        assertThat(scorer.score(ChangeCategory.GENERAL, small, 5000, settings(Sensitivity.MEDIUM, false)).significant()).isFalse();
        assertThat(scorer.score(ChangeCategory.GENERAL, small, 5000, settings(Sensitivity.HIGH, false)).significant()).isTrue();
        assertThat(scorer.score(ChangeCategory.GENERAL, small, 5000, settings(Sensitivity.LOW, false, "max")).significant()).isTrue();
    }

    @Test
    void structureDeltaListsOnlyDifferences() {
        assertThat(ChangeDetector.structureDelta(Map.of("h1", 1, "a", 4), Map.of("h1", 1, "a", 2, "table", 1)))
                .containsExactlyInAnyOrderEntriesOf(Map.of("a", -2, "table", 1));
    }
}
