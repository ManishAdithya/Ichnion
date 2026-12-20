package dev.ichnion.worker;

import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.aws.Mailer;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.ses.model.SesException;

/**
 * Sends queued emails at most once. The row is marked SENDING before the call; if the outcome is ever in doubt it
 * ends as UNKNOWN instead of being sent again. A definite refusal by SES is retried with backoff.
 */
@Component
class EmailSender {

    private static final Logger log = LoggerFactory.getLogger(EmailSender.class);
    private static final int MAX_ATTEMPTS = 5;

    private record Email(String address, String title, String body, UUID monitorId, UUID changeId, int attempts) {
    }

    private final JdbcClient jdbc;
    private final Mailer mailer;
    private final IchnionProperties properties;
    private final MeterRegistry metrics;

    EmailSender(JdbcClient jdbc, Mailer mailer, IchnionProperties properties, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.mailer = mailer;
        this.properties = properties;
        this.metrics = metrics;
    }

    void send(UUID deliveryId) {
        Email email = jdbc.sql("""
                WITH claimed AS (
                    UPDATE email_deliveries SET status = 'SENDING', attempts = attempts + 1, updated_at = now()
                    WHERE id = ? AND status = 'PENDING' RETURNING notification_id, attempts)
                SELECT u.email AS address, n.title, n.body, n.monitor_id, n.change_id, c.attempts
                FROM claimed c JOIN notifications n ON n.id = c.notification_id JOIN users u ON u.id = n.user_id""")
                .param(deliveryId).query(Email.class).optional().orElse(null);
        if (email == null) {
            return;
        }
        try {
            String messageId = mailer.send(email.address(), email.title(), text(email));
            jdbc.sql("""
                    UPDATE email_deliveries SET status = 'SENT', provider_message_id = ?, sent_at = now(), updated_at = now(),
                        error_message = NULL WHERE id = ?""").params(messageId, deliveryId).update();
            count("sent");
        } catch (SesException e) {
            retry(deliveryId, email.attempts(), e);
        } catch (SdkClientException e) {
            if (neverConnected(e)) {
                retry(deliveryId, email.attempts(), e);
            } else {
                finish(deliveryId, "UNKNOWN", e);
            }
        }
    }

    private String text(Email email) {
        String path = email.changeId() != null ? "/app/changes/" + email.changeId() : "/app/monitors/" + email.monitorId();
        return email.body() + "\n\nSee the evidence: " + properties.baseUrl() + path
                + "\n\n--\nIchnion. Change what you receive: " + properties.baseUrl() + "/app/settings\n";
    }

    private void retry(UUID deliveryId, int attempts, Exception e) {
        if (attempts >= MAX_ATTEMPTS) {
            finish(deliveryId, "FAILED", e);
            return;
        }
        log.warn("Email {} was not accepted, will retry: {}", deliveryId, e.getMessage());
        count("retry");
        jdbc.sql("""
                UPDATE email_deliveries SET status = 'PENDING', error_message = left(?, 500), updated_at = now(),
                    next_attempt_at = now() + interval '1 minute' * power(2, attempts) WHERE id = ?""")
                .params(e.getMessage(), deliveryId).update();
    }

    private void finish(UUID deliveryId, String status, Exception e) {
        log.error("Email {} ended as {}", deliveryId, status, e);
        count(status.toLowerCase(Locale.ROOT));
        jdbc.sql("UPDATE email_deliveries SET status = ?, error_message = left(?, 500), updated_at = now() WHERE id = ?")
                .params(status, e.getMessage(), deliveryId).update();
    }

    private static boolean neverConnected(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    private void count(String result) {
        metrics.counter("ichnion.emails", "result", result).increment();
    }
}
