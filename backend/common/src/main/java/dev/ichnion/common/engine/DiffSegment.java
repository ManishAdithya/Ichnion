package dev.ichnion.common.engine;

import java.util.List;

/**
 * One row of a comparison. Line numbers are 1-based and null on the side where the line does not exist.
 *
 * @param tokens word-level detail, present only for MODIFIED rows
 */
public record DiffSegment(Type type, Integer oldLine, Integer newLine, String oldText, String newText, List<Token> tokens) {

    public enum Type { EQUAL, ADDED, REMOVED, MODIFIED }

    public enum Op { EQUAL, INSERT, DELETE }

    public record Token(Op op, String text) {
    }
}
