package dev.ichnion.worker;

import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import dev.ichnion.common.model.Change;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.Repositories.Changes;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.model.Repositories.Users;
import dev.ichnion.common.model.User;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Decides who hears about an event. The unique dedupe key makes handling the same event twice harmless. */
@Component
class Notifier {

    private static final Logger log = LoggerFactory.getLogger(Notifier.class);
    private static final int IMPORTANT_SCORE = 50;

    private final Changes changes;
    private final Monitors monitors;
    private final Users users;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final MessageQueue queue;

    Notifier(Changes changes, Monitors monitors, Users users, JdbcClient jdbc, TransactionTemplate transaction, MessageQueue queue) {
        this.changes = changes;
        this.monitors = monitors;
        this.users = users;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.queue = queue;
    }

    void changeDetected(UUID changeId, String correlationId) {
        Change change = changes.findById(changeId).orElse(null);
        if (change == null || !change.isSignificant() || change.isRepeated()) {
            return;
        }
        Monitor monitor = monitors.findById(change.getMonitorId()).orElseThrow();
        User user = users.findById(monitor.getUserId()).orElseThrow();
        boolean email = monitor.isNotifyEmail() && wantsEmail(user) && change.getScore() >= user.getEmailMinScore();
        if (!monitor.isNotifyInApp() && !email) {
            return;
        }
        Optional<UUID> delivery = transaction.execute(tx -> insert(user.getId(), monitor, changeId, "CHANGE",
                monitor.getName() + ": " + change.getHeadline(), summary(change), change.getScore() >= IMPORTANT_SCORE,
                monitor.isNotifyInApp(), email, "change:" + changeId));
        delivery.ifPresent(id -> requestEmail(id, correlationId));
    }

    /** Joins the caller's transaction. The sweeper sends the email. */
    void monitorSuspended(Monitor monitor, UUID jobId, String reason) {
        User user = users.findById(monitor.getUserId()).orElseThrow();
        insert(user.getId(), monitor, null, "MONITOR_SUSPENDED", monitor.getName() + ": monitoring suspended",
                "Checks kept failing, so this monitor was stopped. Last error: " + reason, true, true,
                monitor.isNotifyEmail() && wantsEmail(user), "suspended:" + jobId);
    }

    private static boolean wantsEmail(User user) {
        return user.isEmailNotifications() && user.getEmailVerifiedAt() != null;
    }

    /** Returns the email delivery to send, if this call created one. */
    private Optional<UUID> insert(UUID userId, Monitor monitor, UUID changeId, String type, String title, String body,
                                  boolean important, boolean inApp, boolean email, String dedupeKey) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.sql("""
                INSERT INTO notifications (id, user_id, monitor_id, change_id, type, title, body, important, in_app, dedupe_key)
                VALUES (?, ?, ?, ?, ?, left(?, 200), left(?, 1200), ?, ?, ?) ON CONFLICT (dedupe_key) DO NOTHING""")
                .params(id, userId, monitor.getId(), changeId, type, title, body, important, inApp, dedupeKey).update();
        if (inserted == 0 || !email) {
            return Optional.empty();
        }
        UUID deliveryId = UUID.randomUUID();
        jdbc.sql("INSERT INTO email_deliveries (id, notification_id) VALUES (?, ?)").params(deliveryId, id).update();
        return Optional.of(deliveryId);
    }

    private void requestEmail(UUID deliveryId, String correlationId) {
        try {
            queue.send(Queue.EVENTS, Type.EMAIL, deliveryId, correlationId, Duration.ZERO);
        } catch (RuntimeException e) {
            log.warn("Could not queue email {}; the sweeper will retry it", deliveryId, e);
        }
    }

    /** Values when a rule read them, otherwise the exact text. Nothing here is inferred. */
    static String summary(Change change) {
        if (change.getOldValue() != null || change.getNewValue() != null) {
            return "Previous: " + orNone(change.getOldValue()) + "\nCurrent: " + orNone(change.getNewValue());
        }
        return change.getSegments().stream().findFirst()
                .map(s -> "Previous: " + orNone(s.oldText()) + "\nCurrent: " + orNone(s.newText()))
                .orElse("The content was rearranged.");
    }

    private static String orNone(String value) {
        return value == null ? "(not present)" : CheckProcessor.truncate(value, 500);
    }
}
