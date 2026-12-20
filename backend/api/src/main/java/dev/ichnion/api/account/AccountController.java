package dev.ichnion.api.account;

import dev.ichnion.api.auth.AuthService;
import dev.ichnion.api.auth.Password;
import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.security.Guard;
import dev.ichnion.api.security.Sessions;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.engine.Sensitivity;
import dev.ichnion.common.model.Enums.Role;
import dev.ichnion.common.model.Repositories.Users;
import dev.ichnion.common.model.User;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
public class AccountController {

    public record Profile(UUID id, String email, String displayName, Role role, boolean emailNotifications, int emailMinScore,
                          int defaultIntervalMinutes, Sensitivity defaultSensitivity, int retentionDays, Instant createdAt) {
        public static Profile of(User u) {
            return new Profile(u.getId(), u.getEmail(), u.getDisplayName(), u.getRole(), u.isEmailNotifications(), u.getEmailMinScore(),
                    u.getDefaultIntervalMinutes(), u.getDefaultSensitivity(), u.getRetentionDays(), u.getCreatedAt());
        }
    }

    record Settings(@NotBlank @Size(max = 80) String displayName, boolean emailNotifications, @Min(0) @Max(100) int emailMinScore,
                    int defaultIntervalMinutes, @NotNull Sensitivity defaultSensitivity, @Min(7) @Max(365) int retentionDays) {
    }

    record PasswordChange(@NotBlank @Size(max = 200) String currentPassword, @Password String newPassword) {
    }

    record Confirmation(@NotBlank @Size(max = 200) String password) {
    }

    private final Users users;
    private final AuthService auth;
    private final Sessions sessions;
    private final Guard guard;

    AccountController(Users users, AuthService auth, Sessions sessions, Guard guard) {
        this.users = users;
        this.auth = auth;
        this.sessions = sessions;
        this.guard = guard;
    }

    @GetMapping
    Profile me(@AuthenticationPrincipal CurrentUser user) {
        return Profile.of(users.findById(user.id()).orElseThrow());
    }

    @PutMapping
    @Transactional
    public Profile update(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Settings body) {
        if (!List.of(60, 360, 720, 1440).contains(body.defaultIntervalMinutes())) {
            throw ApiException.badRequest("INVALID_INTERVAL", "Choose one of the offered intervals");
        }
        User entity = users.findById(user.id()).orElseThrow();
        entity.setDisplayName(body.displayName().strip());
        entity.setEmailNotifications(body.emailNotifications());
        entity.setEmailMinScore(body.emailMinScore());
        entity.setDefaultIntervalMinutes(body.defaultIntervalMinutes());
        entity.setDefaultSensitivity(body.defaultSensitivity());
        entity.setRetentionDays(body.retentionDays());
        return Profile.of(entity);
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody PasswordChange body) {
        guard.limit("confirm-password", user.id(), 10, Duration.ofHours(1));
        auth.changePassword(user.id(), user.sessionId(), body.currentPassword(), body.newPassword());
    }

    @GetMapping("/sessions")
    List<Sessions.Info> sessions(@AuthenticationPrincipal CurrentUser user) {
        return sessions.list(user);
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        if (!sessions.revoke(user.id(), id)) {
            throw ApiException.notFound("Session");
        }
    }

    /** POST rather than DELETE because it carries the password in its body. */
    @PostMapping("/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Confirmation body, HttpServletResponse response) {
        guard.limit("confirm-password", user.id(), 10, Duration.ofHours(1));
        auth.deleteAccount(user.id(), body.password());
        sessions.clearCookie(response);
    }
}
