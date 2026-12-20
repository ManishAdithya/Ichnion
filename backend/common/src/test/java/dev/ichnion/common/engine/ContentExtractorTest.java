package dev.ichnion.common.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.ichnion.common.net.FetchException;
import dev.ichnion.common.net.FetchException.Code;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ContentExtractorTest {

    private final ContentExtractor extractor = new ContentExtractor();

    private ExtractedContent extract(String html) {
        return extractor.extract(html, "http://site.com/", null);
    }

    @Test
    void keepsContentAndDropsScriptsStylesAndNavigation() {
        ExtractedContent content = extract("""
                <html><head><title> My  page </title><style>p{}</style></head><body>
                <nav><a href=/>Home</a></nav><div id="cookie-banner">We use cookies</div>
                <h1>Jobs</h1><p>Apply <b>by</b>\u00a0 Monday</p><script>track()</script>
                <p hidden>secret</p><p style="display: none">gone</p>
                <table><tr><th>Location</th><td><p>Pune</p></td></tr></table>
                <footer>(c) us</footer></body></html>""");
        assertThat(content.title()).isEqualTo("My page");
        assertThat(content.lines()).containsExactly("Jobs", "Apply by Monday", "Location | Pune");
        assertThat(content.structure()).containsEntry("h1", 1).containsEntry("tr", 1);
    }

    @Test
    void hashIgnoresMarkupAndWhitespaceButNotText() {
        String hash = extract("<div><p>Hello world</p></div>").contentHash();
        assertThat(hash).hasSize(64).isEqualTo(Hashing.sha256("Hello world"));
        assertThat(extract("<section class=x><p id=a>Hello \n  world\u200b</p></section>").contentHash()).isEqualTo(hash);
        assertThat(extract("<p>Hello World</p>").contentHash()).isNotEqualTo(hash);
    }

    @Test
    void masksTextThatDiffersOnEveryVisit() {
        String first = extract("<p>Posted 3 minutes ago</p><p>1,204 views</p><p>Now 10:22:01</p>").contentHash();
        ExtractedContent second = extract("<p>Posted an hour ago</p><p>1.3k views</p><p>Now 11:05:59</p>");
        assertThat(second.contentHash()).isEqualTo(first);
        assertThat(second.lines()).containsExactly("Posted [relative time]", "[counter]", "Now [clock]");
    }

    @Test
    void selectorLimitsContentAndNestedMatchesAreCountedOnce() {
        String html = "<div class=job><div class=job>Inner</div>Outer</div><p>Other</p>";
        assertThat(extractor.extract(html, "", ".job").lines()).containsExactly("Inner", "Outer");
    }

    @Test
    void missingContentIsAnErrorRatherThanAnEmptyVersion() {
        assertCode("<p>x</p>", "#nope", Code.SELECTOR_NOT_FOUND);
        assertCode("<p>x</p>", "div[", Code.SELECTOR_INVALID);
        assertCode("<div id=root></div><script>render()</script>", null, Code.EMPTY_CONTENT);
    }

    @Test
    void readsPlainTextAndDeclaredCharsets() {
        assertThat(extractor.extract("a <b>\nc".getBytes(StandardCharsets.UTF_8), "text/plain", "", null).lines())
                .containsExactly("a <b>", "c");
        assertThat(extractor.extract("<p>café</p>".getBytes(StandardCharsets.ISO_8859_1),
                "text/html; charset=iso-8859-1", "", null).lines()).containsExactly("café");
    }

    private void assertCode(String html, String selector, Code code) {
        assertThatThrownBy(() -> extractor.extract(html, "", selector)).isInstanceOfSatisfying(FetchException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }
}
