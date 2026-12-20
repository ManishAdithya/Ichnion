package dev.ichnion.api.auth;

import dev.ichnion.api.account.AccountController.Profile;
import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.security.Guard;
import dev.ichnion.api.security.Sessions;
import dev.ichnion.common.model.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);

    record Registration(@NotBlank @Email @Size(max = 254) String email, @Password String password,
                        @NotBlank @Size(max = 80) String displayName) {
    }

    record Credentials(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {
    }

    record EmailOnly(@NotBlank @Email @Size(max = 254) String email) {
    }

    record TokenOnly(@NotBlank @Size(max = 100) String token) {
    }

    record PasswordReset(@NotBlank @Size(max = 100) String token, @Password String password) {
    }

    private final AuthService auth;
    private final Sessions sessions;
    private final Guard guard;

    AuthController(AuthService auth, Sessions sessions, Guard guard) {
        this.auth = auth;
        this.sessions = sessions;
        this.guard = guard;
    }

    /** Gives the browser its CSRF cookie before the first POST. */
    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void csrf() {
        // The security filter writes the cookie.
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void register(@Valid @RequestBody Registration body) {
        guard.limit("register", Guard.clientAddress(), 10, HOUR);
        auth.register(body.email(), body.password(), body.displayName());
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resend(@Valid @RequestBody EmailOnly body) {
        guard.limit("mail", AuthService.normalize(body.email()), 5, HOUR);
        auth.resendVerification(body.email());
    }

    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verify(@Valid @RequestBody TokenOnly body) {
        auth.verifyEmail(body.token());
    }

    @PostMapping("/login")
    Profile login(@Valid @RequestBody Credentials body, HttpServletRequest request, HttpServletResponse response) {
        // By address and by account: the first slows one attacker, the second slows many attacking one account.
        guard.limit("login-ip", Guard.clientAddress(), 30, LOGIN_WINDOW);
        guard.limit("login-account", AuthService.normalize(body.email()), 10, LOGIN_WINDOW);
        User user = auth.login(body.email(), body.password());
        sessions.start(user.getId(), request, response);
        return Profile.of(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@AuthenticationPrincipal CurrentUser user, HttpServletResponse response) {
        if (user != null) {
            sessions.revoke(user.id(), user.sessionId());
        }
        sessions.clearCookie(response);
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgot(@Valid @RequestBody EmailOnly body) {
        guard.limit("forgot-ip", Guard.clientAddress(), 20, HOUR);
        guard.limit("mail", AuthService.normalize(body.email()), 5, HOUR);
        auth.forgotPassword(body.email());
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@Valid @RequestBody PasswordReset body) {
        auth.resetPassword(body.token(), body.password());
    }
}
