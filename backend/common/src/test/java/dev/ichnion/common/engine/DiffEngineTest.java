package dev.ichnion.common.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.ichnion.common.engine.DiffSegment.Op;
import dev.ichnion.common.engine.DiffSegment.Token;
import dev.ichnion.common.engine.DiffSegment.Type;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class DiffEngineTest {

    private final DiffEngine engine = new DiffEngine();

    @Test
    void reportsAddedRemovedAndModifiedLines() {
        List<DiffSegment> changes = engine.changes(
                List.of("Intro", "Applications close on January 20.", "Old perk", "End"),
                List.of("Intro", "Applications close on January 25.", "End", "A brand new closing paragraph"));
        assertThat(changes).extracting(DiffSegment::type).containsExactly(Type.MODIFIED, Type.REMOVED, Type.ADDED);
        assertThat(changes.get(0).tokens()).containsExactly(
                new Token(Op.EQUAL, "Applications close on January "), new Token(Op.DELETE, "20"),
                new Token(Op.INSERT, "25"), new Token(Op.EQUAL, "."));
        assertThat(changes.get(0).oldLine()).isEqualTo(2);
        assertThat(changes.get(2).newLine()).isEqualTo(4);
    }

    @Test
    void pairsTheMostSimilarLines() {
        List<DiffSegment> changes = engine.changes(
                List.of("Price: $10 per month"), List.of("Entirely unrelated words here", "Price: $12 per month"));
        assertThat(changes).extracting(DiffSegment::type).containsExactly(Type.ADDED, Type.MODIFIED);
        assertThat(changes.get(1).newText()).isEqualTo("Price: $12 per month");
    }

    @Test
    void identicalInputHasNoChanges() {
        assertThat(engine.changes(List.of("a", "b"), List.of("a", "b"))).isEmpty();
        assertThat(engine.changes(List.of(), List.of())).isEmpty();
    }

    /** Whatever the edit, each side of the comparison must rebuild its version exactly. */
    @Test
    void comparisonNeverLosesOrInventsText() {
        Random random = new Random(7);
        for (int round = 0; round < 300; round++) {
            List<String> before = lines(random);
            List<String> after = lines(random);
            List<DiffSegment> rows = engine.compare(before, after);
            assertThat(rows.stream().map(DiffSegment::oldText).filter(Objects::nonNull)).containsExactlyElementsOf(before);
            assertThat(rows.stream().map(DiffSegment::newText).filter(Objects::nonNull)).containsExactlyElementsOf(after);
            rows.stream().filter(r -> r.tokens() != null).forEach(r -> {
                assertThat(join(r, Op.INSERT)).isEqualTo(r.oldText());
                assertThat(join(r, Op.DELETE)).isEqualTo(r.newText());
            });
        }
    }

    @Test
    @Timeout(10)
    void twoUnrelatedPagesOfMaximumSizeStayAffordable() {
        List<String> before = IntStream.range(0, ContentExtractor.MAX_LINES).mapToObj(i -> "old " + i).toList();
        List<String> after = IntStream.range(0, ContentExtractor.MAX_LINES).mapToObj(i -> "new " + i * 7).toList();
        assertThat(engine.changes(before, after)).hasSize(2 * ContentExtractor.MAX_LINES);
    }

    private static String join(DiffSegment row, Op excluded) {
        return String.join("", row.tokens().stream().filter(t -> t.op() != excluded).map(Token::text).toList());
    }

    private static List<String> lines(Random random) {
        String[] words = {"red", "green", "blue", "one", "two", "$5", "é!"};
        return Stream.generate(() -> String.join(" ", random.ints(1 + random.nextInt(5), 0, words.length)
                .mapToObj(i -> words[i]).toList())).limit(random.nextInt(8)).toList();
    }
}
