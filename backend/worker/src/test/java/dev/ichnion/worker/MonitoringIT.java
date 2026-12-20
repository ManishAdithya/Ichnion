package dev.ichnion.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import dev.ichnion.common.service.SnapshotStore;
import dev.ichnion.common.model.Enums.JobOutcome;
import dev.ichnion.common.model.Enums.MonitorKind;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.model.Repositories.Users;
import dev.ichnion.common.model.User;
import dev.ichnion.common.net.HostResolver;
import dev.ichnion.common.service.JobQueue;
import dev.ichnion.common.testing.Backend;
import dev.ichnion.common.testing.FixtureSite;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The whole worker against PostgreSQL, S3, SQS and SES, watching a site the test edits. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
    "ichnion.fetch.host-spacing=1ms", "ichnion.worker.retry-base=1h", "ichnion.worker.max-attempts=3"})
class MonitoringIT {

    private static final FixtureSite SITE = new FixtureSite();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        Backend.register(registry);
        registry.add("ichnion.fetch.trusted-hosts", SITE::authority);
    }

    @TestConfiguration
    static class LocalDns {
        @Bean
        @Primary
        HostResolver loopbackResolver() {
            return host -> new InetAddress[] {InetAddress.getByName("127.0.0.1")};
        }
    }

    @Autowired private JdbcClient jdbc;
    @Autowired private Users users;
    @Autowired private Monitors monitors;
    @Autowired private JobQueue jobs;
    @Autowired private JobStore jobStore;
    @Autowired private CheckProcessor checks;
    @Autowired private Scheduler scheduler;
    @Autowired private Housekeeping housekeeping;
    @Autowired private Notifier notifier;
    @Autowired private EmailSender emails;
    @Autowired private MessageQueue queue;
    @Autowired private SnapshotStore store;

    private User user;
    private Monitor monitor;

    @BeforeEach
    void createMonitor() {
        user = new User();
        user.setEmail("user-" + UUID.randomUUID() + "@mail.test");
        user.setPasswordHash("x");
        user.setDisplayName("Test");
        user.setEmailVerifiedAt(Instant.now());
        users.save(user);
        monitor = newMonitor("/" + UUID.randomUUID(), MonitorKind.GENERAL);
    }

    private Monitor newMonitor(String path, MonitorKind kind) {
        Monitor m = new Monitor();
        m.setUserId(user.getId());
        m.setName("Careers");
        m.setUrl(SITE.url(path));
        m.setKind(kind);
        m.setIntervalMinutes(60);
        m.setNextCheckAt(Instant.now().plus(Duration.ofDays(1)));
        return monitors.save(m);
    }

    private void page(String body) {
        SITE.html(path(), "<html><head><title>Careers</title></head><body>" + body + "</body></html>");
    }

    private String path() {
        return monitor.getUrl().substring(monitor.getUrl().indexOf('/', 8));
    }

    /** Runs a check in this thread and returns the finished job. */
    private Map<String, Object> check() {
        UUID id = job();
        checks.process(id, Queue.JOBS);
        return jobRow(id);
    }

    private UUID job() {
        return jobs.create(monitor.getId(), "MANUAL", Instant.now(), "test").orElseThrow();
    }

    private Map<String, Object> jobRow(UUID id) {
        return jdbc.sql("SELECT * FROM monitoring_jobs WHERE id = ?").param(id).query().singleRow();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE monitor_id = ?").param(monitor.getId()).query(Long.class).single();
    }

    @Test
    void aChangedPageBecomesASnapshotAChangeANotificationAndOneEmail() {
        page("<p>Applications close on January 20.</p>");
        UUID first = job();
        jobs.dispatch(first, Queue.JOBS, "test");
        await().atMost(Duration.ofSeconds(30)).until(() -> "BASELINE".equals(jobRow(first).get("outcome")));
        assertThat(count("changes")).isZero();

        page("<p class=new>Applications  close on January 20.</p>");
        assertThat(check()).containsEntry("outcome", "UNCHANGED");
        assertThat(count("snapshots")).isEqualTo(1);

        page("<p>Applications close on January 25.</p>");
        UUID third = job();
        jobs.dispatch(third, Queue.INTERACTIVE, "corr-3");
        await().atMost(Duration.ofSeconds(30)).until(() -> !Backend.emailsTo(user.getEmail()).isEmpty());

        Map<String, Object> change = jdbc.sql("SELECT * FROM changes WHERE monitor_id = ?").param(monitor.getId()).query().singleRow();
        assertThat(change).containsEntry("category", "DEADLINE").containsEntry("headline", "Deadline modified")
                .containsEntry("old_value", "January 20").containsEntry("new_value", "January 25")
                .containsEntry("correlation_id", "test").containsEntry("significant", true);
        Map<String, Object> snapshot = jdbc.sql("SELECT * FROM snapshots WHERE id = ?").param(change.get("snapshot_id")).query().singleRow();
        assertThat(new String(store.find((String) snapshot.get("text_object_key")).orElseThrow(), StandardCharsets.UTF_8))
                .isEqualTo("Applications close on January 25.");
        assertThat(new String(store.find((String) snapshot.get("source_object_key")).orElseThrow(), StandardCharsets.UTF_8)).contains("<title>Careers</title>");
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(Backend.emailsTo(user.getEmail())).singleElement().asString()
                .contains("Careers: Deadline modified", "Previous: January 20", "Current: January 25", "/app/changes/" + change.get("id"));
    }

    @Test
    void repeatedMessagesAndEventsHaveNoExtraEffect() throws Exception {
        page("<p>Price $10</p>");
        check();
        page("<p>Price $12</p>");
        UUID id = job();
        inParallel(6, () -> {
            checks.process(id, Queue.JOBS);
            return null;
        });
        assertThat(count("changes")).isEqualTo(1);
        assertThat(count("snapshots")).isEqualTo(2);

        UUID changeId = jdbc.sql("SELECT id FROM changes WHERE monitor_id = ?").param(monitor.getId()).query(UUID.class).single();
        inParallel(6, () -> {
            notifier.changeDetected(changeId, "test");
            return null;
        });
        UUID delivery = jdbc.sql("SELECT e.id FROM email_deliveries e JOIN notifications n ON n.id = e.notification_id WHERE n.change_id = ?")
                .param(changeId).query(UUID.class).single();
        inParallel(6, () -> {
            emails.send(delivery);
            return null;
        });
        await().atMost(Duration.ofSeconds(20)).until(() -> !Backend.emailsTo(user.getEmail()).isEmpty());
        Thread.sleep(500);
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(Backend.emailsTo(user.getEmail())).hasSize(1);
    }

    @Test
    void aWorkerThatLostItsLeaseCannotFinishTheJob() {
        UUID id = job();
        JobStore.Claim stale = jobStore.claim(id).orElseThrow();
        assertThat(jobStore.claim(id)).isEmpty();
        jdbc.sql("UPDATE monitoring_jobs SET lease_until = now() - interval '1 second' WHERE id = ?").param(id).update();
        JobStore.Claim fresh = jobStore.claim(id).orElseThrow();
        assertThat(jobStore.succeed(stale, JobOutcome.CHANGED, Duration.ZERO, Duration.ZERO)).isFalse();
        assertThat(jobStore.retryLater(stale, "X", "x", true)).isFalse();
        assertThat(jobStore.succeed(fresh, JobOutcome.UNCHANGED, Duration.ZERO, Duration.ZERO)).isTrue();
        assertThat(jobStore.claim(id)).isEmpty();
    }

    @Test
    void concurrentSchedulersCreateOneJobAndKeepTheRhythm() throws Exception {
        page("<p>Hello</p>");
        Instant due = Instant.parse("2026-01-01T00:17:00Z");
        monitor.setNextCheckAt(due);
        monitors.save(monitor);
        inParallel(5, () -> scheduler.scheduleDue());
        assertThat(count("monitoring_jobs")).isEqualTo(1);
        Instant next = monitors.findById(monitor.getId()).orElseThrow().getNextCheckAt();
        assertThat(next).isAfter(Instant.now()).isBefore(Instant.now().plus(Duration.ofHours(1)).plusSeconds(5));
        assertThat(next.toString()).contains(":17:00Z");
    }

    @Test
    void temporaryErrorsRetryAndThenFail() {
        SITE.respond(path(), 503, "text/html", "");
        UUID id = job();
        checks.process(id, Queue.JOBS);
        assertThat(jobRow(id)).containsEntry("status", "RETRY").containsEntry("attempts", 1).containsEntry("error_code", "SERVER_ERROR");
        checks.process(id, Queue.JOBS);
        checks.process(id, Queue.JOBS);
        assertThat(jobRow(id)).containsEntry("status", "FAILED").containsEntry("attempts", 3);
        assertThat(monitors.findById(monitor.getId()).orElseThrow().getConsecutiveFailures()).isEqualTo(1);
        assertThat(count("snapshots")).isZero();
    }

    @Test
    void aMonitorThatKeepsFailingIsSuspendedAndTheOwnerIsToldOnce() {
        SITE.respond(path(), 404, "text/html", "");
        for (int i = 0; i < 6; i++) {
            assertThat(check()).containsEntry("status", "FAILED").containsEntry("error_code", "NOT_FOUND");
        }
        assertThat(monitors.findById(monitor.getId()).orElseThrow().getStatus().name()).isEqualTo("SUSPENDED");
        assertThat(count("notifications")).isEqualTo(1);
    }

    @Test
    void aMissingSelectorIsAFailureAndANewSelectorStartsAFreshBaseline() {
        page("<div id=a>First part</div><div id=b>Second part</div>");
        monitor.setCssSelector("#a");
        monitors.save(monitor);
        assertThat(check()).containsEntry("outcome", "BASELINE");
        monitor = monitors.findById(monitor.getId()).orElseThrow();
        monitor.setCssSelector("#b");
        monitors.save(monitor);
        assertThat(check()).containsEntry("outcome", "BASELINE");
        assertThat(count("changes")).isZero();
        page("<p>Redesigned</p>");
        assertThat(check()).containsEntry("error_code", "SELECTOR_NOT_FOUND");
        assertThat(count("changes")).isZero();
    }

    @Test
    void aPageThatFlipsBackAndForthIsReportedOncePerDirection() {
        for (String price : List.of("$10", "$12", "$10", "$12", "$10")) {
            page("<p>Price " + price + "</p>");
            check();
        }
        List<Boolean> repeated = jdbc.sql("SELECT repeated FROM changes WHERE monitor_id = ? ORDER BY detected_at")
                .param(monitor.getId()).query(Boolean.class).list();
        assertThat(repeated).containsExactly(false, false, true, true);
    }

    @Test
    void jobWatchReportsTheFieldThatChanged() {
        monitor = newMonitor("/" + UUID.randomUUID(), MonitorKind.JOB);
        page("<h1>Graduate engineer</h1><p>Candidates must have no active backlogs.</p>");
        check();
        page("<h1>Graduate engineer</h1><p>Candidates may have up to two active backlogs.</p>");
        check();
        Map<String, Object> change = jdbc.sql("SELECT * FROM changes WHERE monitor_id = ?").param(monitor.getId()).query().singleRow();
        assertThat(change).containsEntry("category", "ELIGIBILITY").containsEntry("headline", "Backlog restriction updated")
                .containsEntry("old_value", "No active backlogs").containsEntry("new_value", "Maximum 2 active backlogs");
    }

    @Test
    void theSweeperRecoversWorkThatWasNeverAnnounced() {
        page("<p>Open: in stock</p>");
        UUID lost = job();
        jdbc.sql("UPDATE monitoring_jobs SET updated_at = now() - interval '2 minutes' WHERE id = ?").param(lost).update();
        housekeeping.sweep();
        await().atMost(Duration.ofSeconds(30)).until(() -> "SUCCEEDED".equals(jobRow(lost).get("status")));

        page("<p>Open: sold out</p>");
        check();
        await().atMost(Duration.ofSeconds(20)).until(() -> count("notifications") == 1);
        jdbc.sql("DELETE FROM notifications WHERE monitor_id = ?").param(monitor.getId()).update();
        jdbc.sql("UPDATE changes SET event_published_at = NULL, created_at = now() - interval '2 minutes' WHERE monitor_id = ?")
                .param(monitor.getId()).update();
        housekeeping.sweep();
        await().atMost(Duration.ofSeconds(20)).until(() -> count("notifications") == 1);
    }

    @Test
    void retentionRemovesOldVersionsAndTheirFilesButNeverTheLatest() {
        for (String text : List.of("one", "two", "three")) {
            page("<p>Version " + text + "</p>");
            check();
        }
        jdbc.sql("UPDATE snapshots SET captured_at = captured_at - interval '400 days', last_seen_at = last_seen_at - interval '400 days' "
                + "WHERE monitor_id = ?").param(monitor.getId()).update();
        String oldKey = jdbc.sql("SELECT text_object_key FROM snapshots WHERE monitor_id = ? ORDER BY captured_at LIMIT 1")
                .param(monitor.getId()).query(String.class).single();
        assertThat(store.find(oldKey)).isPresent();
        housekeeping.cleanUp();
        assertThat(count("snapshots")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM storage_deletions WHERE object_key = ?").param(oldKey).query(Long.class).single()).isZero();
        assertThat(store.find(oldKey)).isEmpty();
        page("<p>Version four</p>");
        assertThat(check()).containsEntry("outcome", "CHANGED");

        // If the latest file itself is lost, checks carry on from a new baseline.
        store.delete(jdbc.sql("SELECT text_object_key FROM snapshots WHERE monitor_id = ?").param(monitor.getId()).query(String.class).list());
        page("<p>Version five</p>");
        assertThat(check()).containsEntry("outcome", "BASELINE");
    }

    @Test
    void previewsReportContentOrAReason() {
        page("<h1>Roles</h1>");
        assertThat(preview(monitor.getUrl(), null)).containsEntry("status", "SUCCEEDED");
        assertThat(preview(monitor.getUrl(), ".none")).containsEntry("status", "FAILED").containsEntry("error_code", "SELECTOR_NOT_FOUND");
        assertThat(preview("http://localhost-alias.com/", null)).containsEntry("error_code", "BLOCKED_DESTINATION");
    }

    private Map<String, Object> preview(String url, String selector) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO preview_requests (id, user_id, url, css_selector) VALUES (?, ?, ?, ?)")
                .params(id, user.getId(), url, selector).update();
        queue.send(Queue.INTERACTIVE, Type.PREVIEW, id, "test", Duration.ZERO);
        await().atMost(Duration.ofSeconds(30)).until(() -> !"PENDING".equals(previewRow(id).get("status")));
        return previewRow(id);
    }

    private Map<String, Object> previewRow(UUID id) {
        return jdbc.sql("SELECT * FROM preview_requests WHERE id = ?").param(id).query().singleRow();
    }

    private static <T> void inParallel(int n, Callable<T> task) throws Exception {
        try (var pool = Executors.newFixedThreadPool(n)) {
            for (var future : pool.invokeAll(IntStream.range(0, n).mapToObj(i -> task).toList())) {
                future.get();
            }
        }
    }
}
