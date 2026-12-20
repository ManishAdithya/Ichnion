package dev.ichnion.api.web;

import java.util.List;

public record PageResult<T>(List<T> items, long total, int page, int size) {

    public static final int MAX_SIZE = 100;

    public static int size(int requested) {
        return Math.max(1, Math.min(requested, MAX_SIZE));
    }

    public static int offset(int page, int size) {
        return Math.min(Math.max(0, page), 10_000) * size(size);
    }

    /** Escapes LIKE wildcards. Null when there is nothing to search for. */
    public static String like(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        return "%" + query.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
