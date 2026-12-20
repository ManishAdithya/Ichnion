package dev.ichnion.common.engine;

import dev.ichnion.common.net.FetchException;
import dev.ichnion.common.net.FetchException.Code;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.jsoup.select.Selector;

/** Layer 1: turns HTML into clean lines of text that stay the same when only markup or decoration changes. */
public final class ContentExtractor {

    /** Bump when the rules change, so a difference caused by new rules is never reported as a page change. */
    public static final int VERSION = 1;
    public static final int MAX_LINES = 5000;
    private static final int MAX_LINE_LENGTH = 4000;

    private static final String NEVER_CONTENT = "script, style, noscript, template, iframe, object, embed, svg, canvas, "
            + "link, meta, [hidden], [aria-hidden=true], [style~=(?i)display\\s*:\\s*none]";
    private static final String BOILERPLATE = "nav, footer, [role=navigation], [role=contentinfo], [role=search], "
            + "[id*=cookie], [class*=cookie-], [id*=consent-], [class*=consent-], [class*=breadcrumb]";
    private static final Set<String> STRUCTURAL = Set.of(
            "h1", "h2", "h3", "h4", "a", "table", "tr", "ul", "ol", "li", "form", "button", "img", "p");

    private record Volatile(Pattern pattern, String replacement) {
    }

    /** Text that differs on every visit. Masked rather than removed so the line is still visible. */
    private static final List<Volatile> VOLATILE = List.of(
            new Volatile(Pattern.compile("(?i)\\b(?:(?:\\d+|an?|few)\\s+)(?:seconds?|secs?|minutes?|mins?|hours?|hrs?)\\s+ago\\b|\\bjust now\\b"),
                    "[relative time]"),
            new Volatile(Pattern.compile("(?i)\\b\\d[\\d,.]*[km]?\\s+(?:page\\s?views|views|viewers|visitors|people (?:are )?(?:viewing|watching|looking))\\b"),
                    "[counter]"),
            new Volatile(Pattern.compile("\\b\\d{1,2}:\\d{2}:\\d{2}\\b"), "[clock]"));

    private static final Pattern INVISIBLE = Pattern.compile("[\\u200B-\\u200F\\u2060\\uFEFF\\u00AD]");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0\\u2000-\\u200A\\u202F\\u3000]+");

    public ExtractedContent extract(byte[] body, String contentType, String baseUrl, String cssSelector) {
        if (contentType != null && contentType.toLowerCase().startsWith("text/plain")) {
            Document plain = Document.createShell(baseUrl);
            for (String line : new String(body, java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                plain.body().appendElement("p").text(line);
            }
            return extract(plain, null);
        }
        try {
            return extract(Jsoup.parse(new ByteArrayInputStream(body), charset(contentType), baseUrl), cssSelector);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ExtractedContent extract(String html, String baseUrl, String cssSelector) {
        return extract(Jsoup.parse(html, baseUrl), cssSelector);
    }

    private ExtractedContent extract(Document document, String cssSelector) {
        String title = clean(document.title());
        document.select(NEVER_CONTENT).remove();
        Elements roots;
        if (cssSelector == null || cssSelector.isBlank()) {
            document.select(BOILERPLATE).remove();
            roots = new Elements(document.body());
        } else {
            roots = select(document, cssSelector);
        }

        Lines lines = new Lines();
        Map<String, Integer> structure = new TreeMap<>();
        for (Element root : roots) {
            NodeTraversor.traverse(lines, root);
            lines.flush();
            root.getAllElements().forEach(e -> {
                if (STRUCTURAL.contains(e.normalName())) {
                    structure.merge(e.normalName(), 1, Integer::sum);
                }
            });
        }
        if (lines.out.isEmpty()) {
            throw new FetchException(Code.EMPTY_CONTENT,
                    "No readable text was found. The page may need JavaScript rendering or a different selector");
        }
        List<String> result = List.copyOf(lines.out);
        return new ExtractedContent(title, result, Hashing.sha256(String.join("\n", result)),
                structure, Hashing.sha256(structure.toString()), lines.truncated);
    }

    /** Throws SELECTOR_INVALID unless the selector parses. */
    public static void checkSelector(String cssSelector) {
        try {
            new Document("").select(cssSelector);
        } catch (Selector.SelectorParseException | IllegalArgumentException e) {
            throw new FetchException(Code.SELECTOR_INVALID, "That CSS selector is not valid");
        }
    }

    private static Elements select(Document document, String cssSelector) {
        checkSelector(cssSelector);
        Elements matched = document.select(cssSelector);
        if (matched.isEmpty()) {
            // Reported as a failure, because "everything was removed" would be a false change.
            throw new FetchException(Code.SELECTOR_NOT_FOUND, "Nothing on the page matches the CSS selector");
        }
        // Drop matches nested in other matches so their text is not counted twice.
        Elements outermost = new Elements();
        for (Element element : matched) {
            if (element.parents().stream().noneMatch(matched::contains)) {
                outermost.add(element);
            }
        }
        return outermost;
    }

    static String clean(String raw) {
        String text = Normalizer.normalize(raw, Normalizer.Form.NFC);
        text = INVISIBLE.matcher(text).replaceAll("");
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }

    private static String charset(String contentType) {
        if (contentType == null) {
            return null;
        }
        var matcher = Pattern.compile("(?i)charset=\"?([\\w.:-]+)").matcher(contentType);
        try {
            return matcher.find() && java.nio.charset.Charset.isSupported(matcher.group(1)) ? matcher.group(1) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Collects text block by block. A table row becomes one line with its cells separated by " | ". */
    private static final class Lines implements NodeVisitor {
        private final List<String> out = new ArrayList<>();
        private final StringBuilder current = new StringBuilder();
        private int cellDepth;
        private boolean truncated;

        @Override
        public void head(Node node, int depth) {
            if (node instanceof TextNode text) {
                current.append(text.getWholeText());
            } else if (node instanceof Element element) {
                if (isCell(element)) {
                    if (!current.isEmpty()) {
                        current.append(" | ");
                    }
                    cellDepth++;
                } else if (breaksLine(element)) {
                    breakLine();
                }
            }
        }

        @Override
        public void tail(Node node, int depth) {
            if (node instanceof Element element) {
                if (isCell(element)) {
                    cellDepth--;
                } else if (breaksLine(element)) {
                    breakLine();
                }
            }
        }

        private void breakLine() {
            if (cellDepth > 0) {
                current.append(' ');
            } else {
                flush();
            }
        }

        private void flush() {
            String line = clean(current.toString());
            current.setLength(0);
            for (Volatile v : VOLATILE) {
                line = v.pattern().matcher(line).replaceAll(v.replacement());
            }
            boolean repeat = !out.isEmpty() && out.get(out.size() - 1).equals(line);
            if (line.isEmpty() || repeat || line.chars().noneMatch(Character::isLetterOrDigit)) {
                return;
            }
            if (out.size() >= MAX_LINES) {
                truncated = true;
                return;
            }
            out.add(line.length() > MAX_LINE_LENGTH ? line.substring(0, MAX_LINE_LENGTH) : line);
        }

        private static boolean isCell(Element element) {
            return element.normalName().equals("td") || element.normalName().equals("th");
        }

        private static boolean breaksLine(Element element) {
            return element.isBlock() || element.normalName().equals("br") || element.normalName().equals("option");
        }
    }
}
