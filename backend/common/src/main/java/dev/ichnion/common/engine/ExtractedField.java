package dev.ichnion.common.engine;

/**
 * @param value  what the rule read, or null when the page gives conflicting values
 * @param source the exact line it came from
 */
public record ExtractedField(String value, String source) {

    public boolean certain() {
        return value != null;
    }
}
