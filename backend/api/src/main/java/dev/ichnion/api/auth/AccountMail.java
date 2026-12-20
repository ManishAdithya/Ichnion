package dev.ichnion.api.auth;

import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.service.Mailer;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Account emails. Sent after commit and off the request thread, so response times do not show whether an account
 * exists. If SES refuses one, the user asks for another.
 */
@Component
class AccountMail {

    private static final Logger log = LoggerFactory.getLogger(AccountMail.class);

    private final Mailer mailer;
    private final String baseUrl;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);

    AccountMail(Mailer mailer, IchnionProperties properties) {
        this.mailer = mailer;
        this.baseUrl = properties.baseUrl();
    }

    void verify(String to, String token) {
        send(to, "Confirm your Ichnion account", "Welcome to Ichnion.\n\nConfirm your email address:\n"
                + link("/verify-email", token) + "\n\nThe link works once and expires in 24 hours. "
                + "If you did not create an account, ignore this email.\n");
    }

    void alreadyRegistered(String to) {
        send(to, "You already have an Ichnion account", "Someone tried to register with this address, "
                + "but it already has an account.\n\nSign in: " + baseUrl + "/login\nForgot your password: " + baseUrl
                + "/forgot-password\n\nIf this was not you, you can ignore this email.\n");
    }

    void resetPassword(String to, String token) {
        send(to, "Reset your Ichnion password", "Choose a new password:\n" + link("/reset-password", token)
                + "\n\nThe link works once and expires in 30 minutes. If you did not ask for it, ignore this email.\n");
    }

    void passwordChanged(String to) {
        send(to, "Your Ichnion password was changed", "Your password was changed and other devices were signed out.\n\n"
                + "If this was not you, reset it now: " + baseUrl + "/forgot-password\n");
    }

    /** The token goes in the fragment, which browsers never send to servers or put in a Referer header. */
    private String link(String path, String token) {
        return baseUrl + path + "#token=" + token;
    }

    private void send(String to, String subject, String text) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                executor.execute(() -> {
                    try {
                        mailer.send(to, subject, text);
                    } catch (RuntimeException e) {
                        log.error("Could not send account email \"{}\"", subject, e);
                    }
                });
            }
        });
    }

    @PreDestroy
    void close() {
        executor.close();
    }
}
