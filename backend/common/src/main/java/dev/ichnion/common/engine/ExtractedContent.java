package dev.ichnion.common.engine;

import java.util.List;
import java.util.Map;

/**
 * The readable content of a page after normalisation.
 *
 * @param lines     one entry per block of text, in document order
 * @param structure how many headings, links, tables and similar the content holds
 */
public record ExtractedContent(String title, List<String> lines, String contentHash,
                               Map<String, Integer> structure, String structureHash, boolean truncated) {

    public String text() {
        return String.join("\n", lines);
    }
}
