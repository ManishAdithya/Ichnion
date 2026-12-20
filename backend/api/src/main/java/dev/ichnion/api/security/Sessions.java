package dev.ichnion.api.security;

import dev.ichnion.common.IchnionProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Server-side sessions. The browser holds a random token in an HttpOnly cookie; the database holds its hash. */
@Component
public class Sessions {

    private static final Duration LIFETIME = Duration.ofDays(30);
    private static final int IDLE_DAYS = 14;

    public record Info(UUID id, String userAgent, String ipAddress, Instant createdAt, Instant lastSeenAt, boolean current) {
    }

    private final JdbcClient jdbc;
    private final boolean secure;
    private final String cookieName;

    Sessions(JdbcClient jdbc, IchnionProperties properties) {
        this.jdbc = jdbc;
        this.secure = properties.baseUrl().startsWith("https://");
        // The __Host- prefix makes browsers refuse the cookie unless it is secure and bound to this exact host.
        this.cookieName = secure ? "__Host-ichnion_session" : "ichnion_session";
    }

    boolean secure() {
        return secure;
    }

    public void start(UUID userId, HttpServletRequest request, HttpServletResponse response) {
        String token = Tokens.create(32);
        String agent = request.getHeader("User-Agent");
        jdbc.sql("""
                INSERT INTO sessions (id, user_id, token_hash, user_agent, ip_address, expires_at)
                VALUES (?, ?, ?, left(?, 255), ?, now() + ? * interval '1 second')""")
                .params(UUID.randomUUID(), userId, Tokens.hash(token), agent, request.getRemoteAddr(), LIFETIME.toSeconds())
                .update();
        writeCookie(response, token, LIFETIME);
    }

    Optional<CurrentUser> resolve(HttpServletRequest request) {
        if (request.getCookies() == null) {
            return Optional.empty();
        }
        for (Cookie cookie : request.getCookies()) {
            if (cookie.getName().equals(cookieName)) {
                return lookup(Tokens.hash(cookie.getValue()));
            }
        }
        return Optional.empty();
    }

    private Optional<CurrentUser> lookup(String hash) {
        Optional<CurrentUser> user = jdbc.sql("""
                SELECT u.id, u.email, u.role, s.id AS session_id FROM sessions s JOIN users u ON u.id = s.user_id
                WHERE s.token_hash = ? AND s.expires_at > now() AND s.last_seen_at > now() - ? * interval '1 day'""")
                .params(hash, IDLE_DAYS).query(CurrentUser.class).optional();
        // At most one write every few minutes per session.
        user.ifPresent(u -> jdbc.sql("UPDATE sessions SET last_seen_at = now() WHERE id = ? AND last_seen_at < now() - interval '5 minutes'")
                .param(u.sessionId()).update());
        return user;
    }

    public List<Info> list(CurrentUser user) {
        return jdbc.sql("""
                SELECT id, user_agent, ip_address, created_at, last_seen_at, id = ? AS current FROM sessions
                WHERE user_id = ? AND expires_at > now() ORDER BY last_seen_at DESC""")
                .params(user.sessionId(), user.id()).query(Info.class).list();
    }

    public boolean revoke(UUID userId, UUID sessionId) {
        return jdbc.sql("DELETE FROM sessions WHERE id = ? AND user_id = ?").params(sessionId, userId).update() == 1;
    }

    /** Ends every session of the user, except one when given. */
    public void revokeAll(UUID userId, UUID except) {
        jdbc.sql("DELETE FROM sessions WHERE user_id = ? AND id IS DISTINCT FROM ?::uuid").params(userId, except).update();
    }

    public void clearCookie(HttpServletResponse response) {
        writeCookie(response, "", Duration.ZERO);
    }

    private void writeCookie(HttpServletResponse response, String value, Duration maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(cookieName, value)
                .httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(maxAge).build().toString());
    }
}
