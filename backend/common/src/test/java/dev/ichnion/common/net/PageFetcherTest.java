package dev.ichnion.common.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.ichnion.common.net.FetchException.Code;
import dev.ichnion.common.testing.FixtureSite;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the real HTTP client through the real egress guard against a local site. Only DNS is simulated. */
class PageFetcherTest {

    private final FixtureSite site = new FixtureSite();
    private final FixtureSite internal = new FixtureSite().html("/", "<p>internal secret</p>").html("/robots.txt", "");
    private HostResolver resolver = host -> switch (host) {
        case "fixture.test" -> loopback();
        case "internal-alias.com" -> new InetAddress[] {InetAddress.getByName("10.0.0.5")};
        case "mixed.com" -> new InetAddress[] {InetAddress.getByName("93.184.216.34"), InetAddress.getByName("127.0.0.1")};
        case "metadata-alias.com" -> new InetAddress[] {InetAddress.getByName("169.254.169.254")};
        default -> throw new UnknownHostException(host);
    };
    private UrlPolicy policy;
    private EgressGuard guard;
    private PageFetcher fetcher;

    @BeforeEach
    void start() throws Exception {
        policy = new UrlPolicy(Set.of(site.authority()));
        guard = new EgressGuard(policy, host -> resolver.resolve(host), 1000, 2000, 5_000_000);
        fetcher = new PageFetcher(policy, guard, (host, spacing) -> { },
                new PageFetcher.Options("IchnionBot/1.0", Duration.ofMillis(1500), 100_000, 3, Duration.ZERO));
    }

    @AfterEach
    void stop() throws Exception {
        fetcher.close();
        guard.close();
        site.close();
        internal.close();
    }

    @Test
    void fetchesAPageAndFollowsRedirects() {
        site.redirect("/old", "/new?x=1").html("/new", "<p>Hello</p>");
        PageFetcher.Page page = fetcher.fetch(site.url("/old"));
        assertThat(page.finalUrl()).hasToString(site.url("/new?x=1"));
        assertThat(new String(page.body(), StandardCharsets.UTF_8)).contains("Hello");
        assertThat(site.requests()).contains("/robots.txt", "/old", "/new?x=1");
    }

    @Test
    void redirectsToInternalDestinationsAreBlocked() {
        String[] targets = {"http://127.0.0.1:" + internal.port() + "/", "http://169.254.169.254/latest/meta-data/",
            "http://localhost/", "http://internal-alias.com/", "http://metadata-alias.com/", "http://[::1]/"};
        for (String target : targets) {
            site.redirect("/go", target);
            assertCode("/go", Code.BLOCKED_DESTINATION);
        }
        site.redirect("/go", "file:///etc/passwd");
        assertCode("/go", Code.INVALID_URL);
        assertThat(internal.requests()).isEmpty();
    }

    @Test
    void hostsThatResolvePrivatelyAreBlockedEvenWhenOneAnswerIsPublic() {
        for (String host : new String[] {"internal-alias.com", "mixed.com", "metadata-alias.com"}) {
            assertThatThrownBy(() -> fetcher.fetch("http://" + host + "/")).isInstanceOfSatisfying(FetchException.class,
                    e -> assertThat(e.code()).isEqualTo(Code.BLOCKED_DESTINATION));
        }
    }

    /** The name is public for the early checks and flips to loopback when the guard resolves it to connect. */
    @Test
    void dnsRebindingIsStoppedAtConnectTime() throws Exception {
        AtomicInteger lookups = new AtomicInteger();
        resolver = host -> lookups.incrementAndGet() <= 2
                ? new InetAddress[] {InetAddress.getByName("93.184.216.34")} : loopback();
        assertThatThrownBy(() -> fetcher.fetch("http://rebind.com/")).isInstanceOfSatisfying(FetchException.class,
                e -> assertThat(e.code()).isEqualTo(Code.BLOCKED_DESTINATION));
        // Two early checks passed. This is the guard's own lookup, the one it would have connected with.
        assertThat(lookups.get()).isEqualTo(3);
    }

    @Test
    void theGuardItselfRefusesForbiddenTargets() throws Exception {
        assertThat(rawProxy("CONNECT 127.0.0.1:" + internal.port() + " HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 403");
        assertThat(rawProxy("CONNECT internal-alias.com:443 HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 403");
        assertThat(rawProxy("CONNECT fixture.test:22 HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 403");
        assertThat(rawProxy("GET http://127.0.0.1:" + internal.port() + "/ HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 403");
        assertThat(rawProxy("POST " + site.url("/") + " HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 405");
        assertThat(rawProxy("nonsense\r\n\r\n")).startsWith("HTTP/1.1 400");
        assertThat(internal.requests()).isEmpty();
    }

    @Test
    void limitsSizeTimeAndRedirects() {
        site.html("/big", "x".repeat(100_001)).drip("/slow").redirect("/loop", "/loop");
        site.route("/bomb", exchange -> {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
                gzip.write(new byte[20_000_000]);
            }
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            exchange.sendResponseHeaders(200, out.size());
            exchange.getResponseBody().write(out.toByteArray());
        });
        assertCode("/big", Code.RESPONSE_TOO_LARGE);
        assertCode("/bomb", Code.RESPONSE_TOO_LARGE);
        assertCode("/slow", Code.TIMEOUT);
        assertCode("/loop", Code.TOO_MANY_REDIRECTS);
    }

    @Test
    void respectsRobotsAndAccessRestrictions() {
        site.respond("/robots.txt", 200, "text/plain", "User-agent: *\nDisallow: /private\n")
                .html("/private", "<p>x</p>").respond("/login", 401, "text/html", "").respond("/paywall", 402, "text/html", "")
                .respond("/denied", 403, "text/html", "").respond("/busy", 429, "text/html", "")
                .respond("/down", 503, "text/html", "").respond("/pdf", 200, "application/pdf", "%PDF");
        assertCode("/private", Code.ROBOTS_DISALLOWED);
        assertThat(site.requests()).doesNotContain("/private");
        assertCode("/login", Code.ACCESS_RESTRICTED);
        assertCode("/paywall", Code.ACCESS_RESTRICTED);
        assertCode("/denied", Code.ACCESS_RESTRICTED);
        assertCode("/busy", Code.RATE_LIMITED);
        assertCode("/down", Code.SERVER_ERROR);
        assertCode("/missing", Code.NOT_FOUND);
        assertCode("/pdf", Code.UNSUPPORTED_CONTENT);
    }

    @Test
    void anUnavailableRobotsFileMeansWait() {
        site.respond("/robots.txt", 500, "text/plain", "").html("/", "<p>x</p>");
        assertCode("/", Code.ROBOTS_UNAVAILABLE);
    }

    private String rawProxy(String request) throws Exception {
        try (Socket socket = new Socket(guard.address().getAddress(), guard.address().getPort())) {
            socket.setSoTimeout(3000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            return new String(socket.getInputStream().readNBytes(40), StandardCharsets.US_ASCII);
        }
    }

    private void assertCode(String path, Code code) {
        assertThatThrownBy(() -> fetcher.fetch(site.url(path))).isInstanceOfSatisfying(FetchException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    private static InetAddress[] loopback() throws UnknownHostException {
        return new InetAddress[] {InetAddress.getByName("127.0.0.1")};
    }
}
