package dev.ichnion.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import dev.ichnion.common.service.SnapshotStore;
import dev.ichnion.common.testing.Backend;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Talks to the real server over HTTP, with cookies and CSRF handled the way a browser does. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "management.server.port=", "ichnion.admin-emails=admin@mail.test", "ichnion.limits.monitors-per-user=3",
    "ichnion.limits.requests-per-minute=100000"})
class ApiIT {

    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        Backend.register(registry);
    }

    private record Reply(int status, JsonNode body, HttpResponse<String> raw) {
        String code() {
            return body.path("code").asString();
        }
    }

    /** One browser. */
    private final class Browser {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        private boolean sendCsrf = true;
        private String forwardedFor;

        Reply get(String path) {
            return send("GET", path, null);
        }

        Reply post(String path, Object body) {
            return send("POST", path, body);
        }

        Reply send(String method, String path, Object body) {
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
                if (forwardedFor != null) {
                    request.header("X-Forwarded-For", forwardedFor);
                }
                if (sendCsrf && !method.equals("GET")) {
                    if (cookie("XSRF-TOKEN") == null) {
                        get("/api/auth/csrf");
                    }
                    request.header("X-XSRF-TOKEN", cookie("XSRF-TOKEN").getValue());
                }
                HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                boolean isJson = response.headers().firstValue("content-type").orElse("").contains("json");
                return new Reply(response.statusCode(), json.readTree(isJson ? response.body() : "{}"), response);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        HttpCookie cookie(String name) {
            return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).findFirst().orElse(null);
        }
    }

    @LocalServerPort private int port;
    @Autowired private JdbcClient jdbc;
    @Autowired private JsonMapper json;
    @Autowired private SnapshotStore store;

    @BeforeEach
    void resetLimits() {
        jdbc.sql("DELETE FROM rate_limits").update();
    }

    private static String address() {
        return "u" + UUID.randomUUID() + "@mail.test";
    }

    private Browser signedIn(String email) {
        Browser browser = new Browser();
        register(browser, email);
        assertThat(browser.post("/api/auth/verify-email", Map.of("token", tokenFrom(email, "Confirm"))).status()).isEqualTo(204);
        assertThat(browser.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).status()).isEqualTo(200);
        return browser;
    }

    private void register(Browser browser, String email) {
        assertThat(browser.post("/api/auth/register", Map.of("email", email, "password", PASSWORD, "displayName", "Ada")).status())
                .isEqualTo(202);
    }

    /** Reads the newest matching email, like a person would. */
    private static String tokenFrom(String email, String subject) {
        List<String> mails = await().atMost(Duration.ofSeconds(10)).until(
                () -> Backend.emailsTo(email).stream().filter(m -> m.startsWith(subject)).toList(), m -> !m.isEmpty());
        var matcher = Pattern.compile("#token=([\\w-]+)").matcher(mails.get(mails.size() - 1));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static Map<String, Object> monitor(String url) {
        return Map.ofEntries(Map.entry("name", "Careers"), Map.entry("url", url), Map.entry("kind", "GENERAL"),
                Map.entry("intervalMinutes", 60), Map.entry("cssSelector", ""), Map.entry("renderJs", false),
                Map.entry("sensitivity", "MEDIUM"), Map.entry("keywords", List.of("Intern")), Map.entry("categories", List.of("DEADLINE")),
                Map.entry("notifyInApp", true), Map.entry("notifyEmail", true));
    }

    private UUID createMonitor(Browser browser) {
        Reply created = browser.post("/api/monitors", monitor("https://careers.site.com/jobs"));
        assertThat(created.status()).isEqualTo(201);
        return UUID.fromString(created.body().get("id").asString());
    }

    /** Writes the rows and files a worker would have produced. */
    private UUID seedChange(UUID monitorId) {
        UUID a = seedSnapshot(monitorId, "Closes January 20\nSame", "2 days");
        UUID b = seedSnapshot(monitorId, "Closes January 25\nSame", "1 day");
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO changes (id, monitor_id, previous_snapshot_id, snapshot_id, previous_hash, current_hash, previous_seen_at,
                    category, headline, old_value, new_value, segments, observations, structure_delta, score, score_breakdown,
                    significant, correlation_id, detected_at)
                VALUES (?, ?, ?, ?, 'h1', 'h2', now() - interval '2 days', 'DEADLINE', 'Deadline modified', 'January 20', 'January 25',
                    '[{"type":"MODIFIED","oldLine":1,"newLine":1,"oldText":"Closes January 20","newText":"Closes January 25","tokens":[]}]',
                    '[]', '{}', 50, '{"score":50,"categoryPoints":40,"keywordPoints":0,"magnitudePoints":10,"preferencePoints":0,"matchedKeywords":[],"changedRatio":0.2,"significant":true}',
                    true, 'c', now())""").params(id, monitorId, a, b).update();
        return id;
    }

    private UUID seedSnapshot(UUID monitorId, String text, String age) {
        UUID id = UUID.randomUUID();
        store.put(id + "/t", text.getBytes(StandardCharsets.UTF_8));
        store.put(id + "/s", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        jdbc.sql("""
                INSERT INTO snapshots (id, monitor_id, job_id, content_hash, structure_hash, text_object_key, source_object_key, final_url,
                    http_status, byte_size, line_count, extraction, captured_at, last_seen_at)
                VALUES (?, ?, ?, 'h', 's', ?, ?, 'https://careers.site.com/jobs', 200, 10, 2,
                    '{"version":1,"config":"c","structure":{"p":1},"jobFields":{},"truncated":false}', now() - ?::interval, now() - ?::interval)""")
                .params(id, monitorId, UUID.randomUUID(), id + "/t", id + "/s", age, age).update();
        return id;
    }

    @Test
    void accountLifecycle() {
        String email = address();
        Browser browser = new Browser();
        register(browser, email.toUpperCase());
        Map<String, String> credentials = Map.of("email", email, "password", PASSWORD);
        assertThat(browser.post("/api/auth/login", credentials).code()).isEqualTo("EMAIL_NOT_VERIFIED");
        String token = tokenFrom(email, "Confirm");
        assertThat(browser.post("/api/auth/verify-email", Map.of("token", token)).status()).isEqualTo(204);
        assertThat(browser.post("/api/auth/verify-email", Map.of("token", token)).code()).isEqualTo("INVALID_TOKEN");

        Reply login = browser.post("/api/auth/login", credentials);
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.raw().headers().allValues("set-cookie")).anyMatch(c -> c.startsWith("ichnion_session=")
                && c.contains("HttpOnly") && c.contains("SameSite=Lax"));
        assertThat(browser.get("/api/me").body().get("email").asString()).isEqualTo(email);
        assertThat(browser.get("/api/me").raw().body()).doesNotContainIgnoringCase("password");
        assertThat(jdbc.sql("SELECT password_hash FROM users WHERE email = ?").param(email).query(String.class).single()).startsWith("{bcrypt}");
        assertThat(jdbc.sql("SELECT count(*) FROM sessions WHERE token_hash = ?").param(browser.cookie("ichnion_session").getValue())
                .query(Long.class).single()).isZero();

        // A reset signs every device out and works once.
        Browser other = new Browser();
        assertThat(other.post("/api/auth/forgot-password", Map.of("email", email)).status()).isEqualTo(202);
        Map<String, String> reset = Map.of("token", tokenFrom(email, "Reset"), "password", "a brand new secret");
        assertThat(other.post("/api/auth/reset-password", reset).status()).isEqualTo(204);
        assertThat(other.post("/api/auth/reset-password", reset).code()).isEqualTo("INVALID_TOKEN");
        assertThat(browser.get("/api/me").status()).isEqualTo(401);
        assertThat(other.post("/api/auth/login", credentials).code()).isEqualTo("BAD_CREDENTIALS");
        assertThat(other.post("/api/auth/login", Map.of("email", email, "password", "a brand new secret")).status()).isEqualTo(200);

        assertThat(other.post("/api/me/delete", Map.of("password", "wrong password")).code()).isEqualTo("WRONG_PASSWORD");
        assertThat(other.post("/api/me/delete", Map.of("password", "a brand new secret")).status()).isEqualTo(204);
        assertThat(other.get("/api/me").status()).isEqualTo(401);
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE email = ?").param(email).query(Long.class).single()).isZero();
    }

    @Test
    void responsesDoNotRevealWhoHasAnAccount() {
        String email = address();
        signedIn(email);
        Browser stranger = new Browser();
        Reply known = stranger.post("/api/auth/login", Map.of("email", email, "password", "wrong password"));
        Reply unknown = stranger.post("/api/auth/login", Map.of("email", address(), "password", "wrong password"));
        assertThat(known.status()).isEqualTo(unknown.status()).isEqualTo(401);
        assertThat(known.body().get("detail")).isEqualTo(unknown.body().get("detail"));
        register(stranger, email);
        assertThat(stranger.post("/api/auth/forgot-password", Map.of("email", address())).status()).isEqualTo(202);
    }

    @Test
    void requestsNeedASessionAndACsrfToken() {
        Browser anonymous = new Browser();
        for (String path : List.of("/api/me", "/api/monitors", "/api/dashboard", "/api/changes", "/api/notifications",
                "/api/collections", "/api/admin/reports")) {
            assertThat(anonymous.get(path).status()).as(path).isEqualTo(401);
        }
        Browser user = signedIn(address());
        assertThat(user.get("/api/admin/reports").status()).isEqualTo(403);
        user.sendCsrf = false;
        assertThat(user.post("/api/monitors", monitor("https://careers.site.com/")).status()).isEqualTo(403);
        assertThat(user.post("/api/auth/logout", null).status()).isEqualTo(403);
    }

    /** The proxy appends the real address on the right. Anything further left was sent by the client. */
    @Test
    void clientAddressComesFromTheProxyAndCannotBeForged() {
        String email = address();
        Browser browser = signedIn(email);
        browser.forwardedFor = "1.2.3.4, 93.184.216.34";
        browser.post("/api/auth/login", Map.of("email", email, "password", PASSWORD));
        JsonNode sessions = browser.get("/api/me/sessions").body();
        JsonNode current = sessions.valueStream().filter(s -> s.get("current").asBoolean()).findFirst().orElseThrow();
        assertThat(current.get("ipAddress").asString()).isEqualTo("93.184.216.34");
    }

    @Test
    void loginAttemptsAreLimitedPerAccount() {
        Browser browser = new Browser();
        Map<String, String> guess = Map.of("email", address(), "password", "guess guess guess");
        for (int i = 0; i < 10; i++) {
            assertThat(browser.post("/api/auth/login", guess).status()).isEqualTo(401);
        }
        assertThat(browser.post("/api/auth/login", guess).status()).isEqualTo(429);
    }

    @Test
    void monitorsCanBeCreatedEditedPausedAndDeleted() {
        Browser browser = signedIn(address());
        UUID id = createMonitor(browser);
        JsonNode detail = browser.get("/api/monitors/" + id).body();
        assertThat(detail.get("checking").asBoolean()).isTrue();
        assertThat(detail.get("keywords").get(0).asString()).isEqualTo("intern");
        assertThat(browser.post("/api/monitors/" + id + "/check", null).code()).isEqualTo("CHECK_IN_PROGRESS");

        Map<String, Object> edited = new java.util.HashMap<>(monitor("https://careers.site.com/new"));
        edited.put("keywords", List.of("remote", "Intern"));
        edited.put("intervalMinutes", 1440);
        assertThat(browser.send("PUT", "/api/monitors/" + id, edited).body().get("keywords")).hasSize(2);
        assertThat(browser.post("/api/monitors/" + id + "/pause", null).body().get("status").asString()).isEqualTo("PAUSED");
        assertThat(browser.post("/api/monitors/" + id + "/resume", null).body().get("status").asString()).isEqualTo("ACTIVE");
        assertThat(browser.get("/api/monitors?q=care&status=ACTIVE").body().get("total").asInt()).isEqualTo(1);
        assertThat(browser.get("/api/monitors?q=100%25").body().get("total").asInt()).isZero();

        createMonitor(browser);
        createMonitor(browser);
        assertThat(browser.post("/api/monitors", monitor("https://careers.site.com/")).code()).isEqualTo("MONITOR_LIMIT");
        assertThat(browser.send("DELETE", "/api/monitors/" + id, null).status()).isEqualTo(204);
        assertThat(browser.get("/api/monitors/" + id).status()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1/", "http://169.254.169.254/latest/meta-data/", "http://localhost:8080/", "http://[::1]/",
        "file:///etc/passwd", "http://postgres:5432/", "http://user:pw@site.com/", "http://site.com:22/", "not a url"})
    void unsafeAddressesAreRefusedEverywhere(String url) {
        Browser browser = signedIn(address());
        assertThat(browser.post("/api/monitors", monitor(url)).status()).isEqualTo(400);
        assertThat(browser.post("/api/previews", Map.of("url", url, "renderJs", false, "kind", "GENERAL")).status()).isEqualTo(400);
    }

    @Test
    void invalidInputIsExplained() {
        Browser browser = signedIn(address());
        Map<String, Object> bad = new java.util.HashMap<>(monitor("https://careers.site.com/"));
        bad.put("name", "");
        Reply reply = browser.post("/api/monitors", bad);
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.body().get("fields").has("name")).isTrue();
        bad.put("name", "ok");
        bad.put("intervalMinutes", 5);
        assertThat(browser.post("/api/monitors", bad).code()).isEqualTo("INVALID_INTERVAL");
        bad.put("intervalMinutes", 60);
        bad.put("cssSelector", "div[");
        assertThat(browser.post("/api/monitors", bad).code()).isEqualTo("SELECTOR_INVALID");
        assertThat(browser.post("/api/auth/register", Map.of("email", "nope", "password", "short", "displayName", "x")).body().get("fields"))
                .hasSize(2);
        assertThat(browser.post("/api/monitors", Map.of("name", "x".repeat(70_000))).status()).isEqualTo(413);
        assertThat(browser.get("/api/monitors/not-a-uuid").status()).isEqualTo(400);
    }

    @Test
    void oneUserCannotReachAnothersData() {
        Browser owner = signedIn(address());
        Browser stranger = signedIn(address());
        UUID monitor = createMonitor(owner);
        UUID change = seedChange(monitor);
        String from = jdbc.sql("SELECT previous_snapshot_id FROM changes WHERE id = ?").param(change).query(String.class).single();
        String to = jdbc.sql("SELECT snapshot_id FROM changes WHERE id = ?").param(change).query(String.class).single();
        UUID collection = UUID.fromString(owner.post("/api/collections", Map.of("name", "Jobs")).body().get("id").asString());

        for (String path : List.of("/api/monitors/" + monitor, "/api/monitors/" + monitor + "/jobs", "/api/monitors/" + monitor + "/snapshots",
                "/api/changes/" + change, "/api/changes/" + change + "/share", "/api/snapshots/" + from + "/source",
                "/api/compare?from=" + from + "&to=" + to, "/api/collections/" + collection)) {
            assertThat(owner.get(path).status()).as("owner " + path).isLessThan(300);
            assertThat(stranger.get(path).status()).as("stranger " + path).isEqualTo(404);
        }
        assertThat(stranger.send("PUT", "/api/monitors/" + monitor, monitor("https://x.site.com/")).status()).isEqualTo(404);
        assertThat(stranger.send("DELETE", "/api/monitors/" + monitor, null).status()).isEqualTo(404);
        assertThat(stranger.post("/api/monitors/" + monitor + "/check", null).status()).isEqualTo(404);
        assertThat(stranger.send("PUT", "/api/changes/" + change + "/share", Map.of("title", "x", "listInExplorer", true)).status()).isEqualTo(404);
        assertThat(stranger.send("PUT", "/api/collections/" + collection + "/monitors/" + monitor, null).status()).isEqualTo(404);
        assertThat(stranger.get("/api/changes").body().get("total").asInt()).isZero();
        assertThat(stranger.get("/api/changes?monitor=" + monitor).body().get("total").asInt()).isZero();
    }

    @Test
    void changesCanBeFilteredComparedAndCounted() {
        Browser browser = signedIn(address());
        UUID monitor = createMonitor(browser);
        UUID change = seedChange(monitor);
        JsonNode detail = browser.get("/api/changes/" + change).body();
        assertThat(detail.get("segments").get(0).get("newText").asString()).isEqualTo("Closes January 25");

        Reply compare = browser.get("/api/compare?from=" + detail.get("previousSnapshotId").asString() + "&to=" + detail.get("snapshotId").asString());
        assertThat(compare.body().get("rows")).hasSize(2);
        assertThat(compare.body().get("rows").get(0).get("type").asString()).isEqualTo("MODIFIED");
        assertThat(compare.raw().body()).doesNotContain("ObjectKey");

        HttpResponse<String> source = browser.get("/api/snapshots/" + detail.get("snapshotId").asString() + "/source").raw();
        assertThat(source.headers().firstValue("content-type").orElseThrow()).startsWith("text/plain");
        assertThat(source.headers().firstValue("x-content-type-options").orElseThrow()).isEqualTo("nosniff");
        assertThat(source.headers().firstValue("content-security-policy").orElseThrow()).contains("sandbox");

        assertThat(browser.get("/api/changes?category=DEADLINE&q=january&significantOnly=true").body().get("total").asInt()).isEqualTo(1);
        assertThat(browser.get("/api/changes?category=PRICE").body().get("total").asInt()).isZero();
        assertThat(browser.get("/api/changes?from=2999-01-01T00:00:00Z").body().get("total").asInt()).isZero();
        JsonNode dashboard = browser.get("/api/dashboard?days=7").body();
        assertThat(dashboard.get("totals").get("changesDetected").asInt()).isEqualTo(1);
        assertThat(dashboard.get("totals").get("checksCompleted").asInt()).isZero();
        assertThat(dashboard.get("daily")).hasSize(7);
        assertThat(dashboard.get("categories").get(0).get("category").asString()).isEqualTo("DEADLINE");
    }

    @Test
    void nothingIsPublicUntilSharedAndApproved() {
        Browser owner = signedIn(address());
        Browser visitor = new Browser();
        Browser admin = jdbc.sql("SELECT count(*) FROM users WHERE email = 'admin@mail.test'").query(Long.class).single() == 0
                ? signedIn("admin@mail.test") : null;
        assertThat(admin).isNotNull();
        UUID change = seedChange(createMonitor(owner));
        String title = "Deadline " + UUID.randomUUID();
        String search = "/api/public/changes?q=" + title.substring(9);
        assertThat(visitor.get(search).body().get("total").asInt()).isZero();

        Map<String, Object> request = Map.of("title", title, "listInExplorer", true);
        Reply shared = owner.send("PUT", "/api/changes/" + change + "/share", request);
        String record = "/api/public/changes/" + shared.body().get("slug").asString();
        assertThat(shared.body().get("status").asString()).isEqualTo("PENDING");
        assertThat(visitor.get(search).body().get("total").asInt()).isZero();
        Reply open = visitor.get(record);
        assertThat(open.status()).isEqualTo(200);
        assertThat(open.raw().body()).doesNotContain("Careers", "intern", "owner", "monitor");

        JsonNode pending = admin.get("/api/admin/records/pending").body();
        String recordId = pending.get(pending.size() - 1).get("id").asString();
        assertThat(admin.post("/api/admin/records/" + recordId + "/review", Map.of("decision", "APPROVE")).status()).isEqualTo(204);
        assertThat(visitor.get(search).body().get("total").asInt()).isEqualTo(1);

        // Editing an approved record sends it back to review.
        owner.send("PUT", "/api/changes/" + change + "/share", request);
        assertThat(visitor.get(search).body().get("total").asInt()).isZero();

        assertThat(visitor.post(record + "/report", Map.of("reason", "PRIVATE_DATA", "details", "my phone number")).status()).isEqualTo(202);
        String report = admin.get("/api/admin/reports").body().get(0).get("id").asString();
        assertThat(admin.post("/api/admin/reports/" + report + "/resolve", Map.of("resolution", "UPHOLD")).status()).isEqualTo(204);
        assertThat(visitor.get(record).status()).isEqualTo(404);
        assertThat(owner.send("PUT", "/api/changes/" + change + "/share", request).code()).isEqualTo("REMOVED");
    }

    @Test
    void collectionsNotificationsAndSettings() {
        String email = address();
        Browser browser = signedIn(email);
        UUID monitor = createMonitor(browser);
        String id = browser.post("/api/collections", Map.of("name", "Jobs", "description", "Places")).body().get("id").asString();
        assertThat(browser.post("/api/collections", Map.of("name", "Jobs")).code()).isEqualTo("DUPLICATE_NAME");
        assertThat(browser.send("PUT", "/api/collections/" + id + "/monitors/" + monitor, null).status()).isEqualTo(204);
        assertThat(browser.get("/api/monitors?collection=" + id).body().get("total").asInt()).isEqualTo(1);
        assertThat(browser.get("/api/collections").body().get(0).get("monitorCount").asInt()).isEqualTo(1);

        UUID notification = UUID.randomUUID();
        jdbc.sql("INSERT INTO notifications (id, user_id, monitor_id, type, title, body, dedupe_key) "
                + "SELECT ?, id, ?, 'CHANGE', 't', 'b', ? FROM users WHERE email = ?").params(notification, monitor, "k" + notification, email).update();
        assertThat(browser.get("/api/notifications/unread-count").body().get("count").asInt()).isEqualTo(1);
        assertThat(browser.post("/api/notifications/" + notification + "/read", null).status()).isEqualTo(204);
        assertThat(browser.get("/api/notifications?unread=true").body().get("total").asInt()).isZero();
        assertThat(signedIn(address()).post("/api/notifications/" + notification + "/unread", null).status()).isEqualTo(404);

        Map<String, Object> settings = Map.of("displayName", "Grace", "emailNotifications", false, "emailMinScore", 40,
                "defaultIntervalMinutes", 360, "defaultSensitivity", "HIGH", "retentionDays", 30);
        assertThat(browser.send("PUT", "/api/me", settings).status()).isEqualTo(200);
        assertThat(browser.get("/api/me").body().get("retentionDays").asInt()).isEqualTo(30);
        assertThat(browser.get("/api/me/sessions").body()).hasSize(1);
        assertThat(browser.get("/actuator/health").status()).isEqualTo(200);
    }
}
