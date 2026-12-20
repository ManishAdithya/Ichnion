package dev.ichnion.api.security;

import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.Correlation;
import dev.ichnion.common.service.RateLimiter;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Per-action rate limits and the audit trail. */
@Component
public class Guard {

    private final RateLimiter limiter;
    private final JdbcClient jdbc;

    Guard(RateLimiter limiter, JdbcClient jdbc) {
        this.limiter = limiter;
        this.jdbc = jdbc;
    }

    public void limit(String action, Object subject, int max, Duration window) {
        // Hash the subject: it may be an email address typed by a stranger, of any length.
        if (!limiter.allow(action + ":" + Tokens.hash(String.valueOf(subject)), max, window)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts. Please try again later");
        }
    }

    public void audit(UUID userId, String action, String entityType, Object entityId) {
        jdbc.sql("""
                INSERT INTO audit_logs (user_id, action, entity_type, entity_id, ip_address, correlation_id)
                VALUES (?, ?, ?, ?, ?, ?)""")
                .params(userId, action, entityType, entityId == null ? null : entityId.toString(), clientAddress(), Correlation.current())
                .update();
    }

    public static String clientAddress() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest().getRemoteAddr() : null;
    }
}
