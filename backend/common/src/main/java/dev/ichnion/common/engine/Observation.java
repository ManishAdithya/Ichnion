package dev.ichnion.common.engine;

/**
 * Something a rule recognised in the changed text.
 *
 * @param label      for example "Deadline modified"
 * @param oldValue   value read from the old text, or null when there was none or it could not be read with certainty
 * @param newValue   the same for the new text
 * @param oldSource  the exact old line, so the reader can check the value
 * @param newSource  the exact new line
 * @param rule       which rule produced this; never a model
 */
public record Observation(ChangeCategory category, String label, String oldValue, String newValue,
                          String oldSource, String newSource, String rule) {

    public boolean hasValues() {
        return oldValue != null || newValue != null;
    }
}
