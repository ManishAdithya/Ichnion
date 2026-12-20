package dev.ichnion.api.auth;

import dev.ichnion.api.security.Guard;
import dev.ichnion.api.security.Sessions;
import dev.ichnion.api.security.Tokens;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.model.Enums.Role;
import dev.ichnion.common.model.Repositories.Users;
import dev.ichnion.common.model.User;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account entry points. None of them reveals whether an address has an account. */
@Service
public class AuthService {

    private static final Duration VERIFY_LIFETIME = Duration.ofHours(24);
    private static final Duration RESET_LIFETIME = Duration.ofMinutes(30);
    private static final String VERIFY_TABLE = "email_verification_tokens";
    private static final String RESET_TABLE = "password_reset_tokens";

    private final Users users;
    private final PasswordEncoder passwords;
    private final JdbcClient jdbc;
    private final AccountMail mail;
    private final Sessions sessions;
    private final Guard guard;
    private final IchnionProperties properties;
    private final Clock clock;
    /** Compared against when the account does not exist, so both cases take the same time. */
    private final String decoyHash;

    AuthService(Users users, PasswordEncoder passwords, JdbcClient jdbc, AccountMail mail, Sessions sessions, Guard guard,
                IchnionProperties properties, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.mail = mail;
        this.sessions = sessions;
        this.guard = guard;
        this.properties = properties;
        this.clock = clock;
        this.decoyHash = passwords.encode(Tokens.create(16));
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public void register(String rawEmail, String password, String displayName) {
        String email = normalize(rawEmail);
        String hash = passwords.encode(password);
        Optional<User> existing = users.findByEmail(email);
        if (existing.isPresent()) {
            mail.alreadyRegistered(email);
            return;
        }
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(hash);
        user.setDisplayName(displayName.strip());
        users.saveAndFlush(user);
        guard.audit(user.getId(), "USER_REGISTERED", "user", user.getId());
        mail.verify(email, issue(VERIFY_TABLE, user.getId(), VERIFY_LIFETIME));
    }

    @Transactional
    public void resendVerification(String rawEmail) {
        users.findByEmail(normalize(rawEmail)).filter(u -> u.getEmailVerifiedAt() == null)
                .ifPresent(u -> mail.verify(u.getEmail(), issue(VERIFY_TABLE, u.getId(), VERIFY_LIFETIME)));
    }

    @Transactional
    public void verifyEmail(String token) {
        User user = redeem(VERIFY_TABLE, token);
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(clock.instant());
        }
        // The address is proven at this point, so it is safe to honour the configured administrators.
        if (properties.adminEmails().stream().anyMatch(a -> normalize(a).equals(user.getEmail()))) {
            user.setRole(Role.ADMIN);
        }
        guard.audit(user.getId(), "EMAIL_VERIFIED", "user", user.getId());
    }

    public User login(String rawEmail, String password) {
        Optional<User> user = users.findByEmail(normalize(rawEmail));
        boolean matches = passwords.matches(password, user.map(User::getPasswordHash).orElse(decoyHash));
        if (user.isEmpty() || !matches) {
            user.ifPresent(u -> guard.audit(u.getId(), "LOGIN_FAILED", "user", u.getId()));
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "The email or password is incorrect");
        }
        if (user.get().getEmailVerifiedAt() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Please confirm your email address first");
        }
        guard.audit(user.get().getId(), "LOGIN", "user", user.get().getId());
        return user.get();
    }

    @Transactional
    public void forgotPassword(String rawEmail) {
        users.findByEmail(normalize(rawEmail))
                .ifPresent(u -> mail.resetPassword(u.getEmail(), issue(RESET_TABLE, u.getId(), RESET_LIFETIME)));
    }

    @Transactional
    public void resetPassword(String token, String password) {
        User user = redeem(RESET_TABLE, token);
        user.setPasswordHash(passwords.encode(password));
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(clock.instant());
        }
        sessions.revokeAll(user.getId(), null);
        guard.audit(user.getId(), "PASSWORD_RESET", "user", user.getId());
        mail.passwordChanged(user.getEmail());
    }

    @Transactional
    public void changePassword(UUID userId, UUID sessionId, String current, String next) {
        User user = users.findById(userId).orElseThrow();
        confirm(user, current);
        user.setPasswordHash(passwords.encode(next));
        sessions.revokeAll(userId, sessionId);
        guard.audit(userId, "PASSWORD_CHANGED", "user", userId);
        mail.passwordChanged(user.getEmail());
    }

    /** Removes the account and everything it owns. Stored pages follow through the storage_deletions table. */
    @Transactional
    public void deleteAccount(UUID userId, String password) {
        User user = users.findById(userId).orElseThrow();
        confirm(user, password);
        guard.audit(userId, "ACCOUNT_DELETED", "user", userId);
        users.delete(user);
    }

    private void confirm(User user, String password) {
        if (!passwords.matches(password, user.getPasswordHash())) {
            throw ApiException.badRequest("WRONG_PASSWORD", "The current password is incorrect");
        }
    }

    /** A new token replaces any earlier unused one. */
    private String issue(String table, UUID userId, Duration lifetime) {
        String token = Tokens.create(32);
        jdbc.sql("UPDATE " + table + " SET used_at = now() WHERE user_id = ? AND used_at IS NULL").param(userId).update();
        jdbc.sql("INSERT INTO " + table + " (id, user_id, token_hash, expires_at) VALUES (?, ?, ?, now() + ? * interval '1 second')")
                .params(UUID.randomUUID(), userId, Tokens.hash(token), lifetime.toSeconds()).update();
        return token;
    }

    /** The UPDATE is the check, so a token cannot be used twice at the same moment. */
    private User redeem(String table, String token) {
        UUID userId = jdbc.sql("UPDATE " + table + " SET used_at = now() WHERE token_hash = ? AND used_at IS NULL "
                        + "AND expires_at > now() RETURNING user_id")
                .param(Tokens.hash(token)).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.badRequest("INVALID_TOKEN", "This link has expired or was already used"));
        return users.findById(userId).orElseThrow();
    }
}
