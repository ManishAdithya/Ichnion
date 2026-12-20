package dev.ichnion.common;

import java.util.UUID;
import org.slf4j.MDC;

/** The id that ties an API request to the job, messages and log lines it causes. */
public final class Correlation {

    public static final String MDC_KEY = "correlationId";

    private Correlation() {
    }

    public static String current() {
        String id = MDC.get(MDC_KEY);
        return id != null ? id : newId();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static void run(String id, Runnable action) {
        try (var ignored = MDC.putCloseable(MDC_KEY, id)) {
            action.run();
        }
    }
}
