package dev.ichnion.common.net;

import java.time.Duration;

/** A page could not be retrieved or read. The code is stable and shown to users; the message is safe to show. */
public class FetchException extends RuntimeException {

    public enum Code {
        INVALID_URL(false),
        BLOCKED_DESTINATION(false),
        DNS_FAILURE(true),
        ROBOTS_DISALLOWED(false),
        ROBOTS_UNAVAILABLE(true),
        ACCESS_RESTRICTED(false),
        NOT_FOUND(false),
        HTTP_ERROR(false),
        SERVER_ERROR(true),
        RATE_LIMITED(true),
        TIMEOUT(true),
        CONNECTION_FAILED(true),
        TOO_MANY_REDIRECTS(false),
        RESPONSE_TOO_LARGE(false),
        UNSUPPORTED_CONTENT(false),
        SELECTOR_INVALID(false),
        SELECTOR_NOT_FOUND(false),
        EMPTY_CONTENT(false),
        RENDER_UNAVAILABLE(false),
        RENDER_FAILED(true),
        HOST_BUSY(true);

        private final boolean retryable;

        Code(boolean retryable) {
            this.retryable = retryable;
        }
    }

    private final Code code;
    private final Duration retryAfter;

    public FetchException(Code code, String message) {
        this(code, message, null, null);
    }

    public FetchException(Code code, String message, Throwable cause) {
        this(code, message, cause, null);
    }

    private FetchException(Code code, String message, Throwable cause, Duration retryAfter) {
        super(message, cause);
        this.code = code;
        this.retryAfter = retryAfter;
    }

    public static FetchException hostBusy(String host, Duration retryAfter) {
        return new FetchException(Code.HOST_BUSY, "Waiting for a free request slot on " + host, null, retryAfter);
    }

    public Code code() {
        return code;
    }

    public boolean retryable() {
        return code.retryable;
    }

    /** Set only for HOST_BUSY. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
