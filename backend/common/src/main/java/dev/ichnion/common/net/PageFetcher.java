package dev.ichnion.common.net;

import dev.ichnion.common.net.FetchException.Code;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/** Retrieves one public page as an identified, polite bot. Redirects are followed by hand so each hop is checked. */
public class PageFetcher implements AutoCloseable {

    public static final String AGENT_TOKEN = "IchnionBot";
    private static final int MAX_ROBOTS_BYTES = 512 * 1024;
    private static final int MAX_CACHED_ROBOTS = 2000;
    private static final Duration ROBOTS_TTL = Duration.ofHours(12);
    private static final Duration MAX_CRAWL_DELAY = Duration.ofSeconds(60);

    public record Options(String userAgent, Duration requestTimeout, int maxBytes, int maxRedirects, Duration hostSpacing) {
    }

    public record Page(URI finalUrl, int status, String contentType, byte[] body) {
    }

    private record Response(int status, String contentType, String location, boolean challenged, byte[] body) {
    }

    private record CachedRobots(RobotsRules rules, Instant expires) {
    }

    private final UrlPolicy policy;
    private final EgressGuard guard;
    private final HostGate gate;
    private final Options options;
    private final HttpClient client;
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("fetch-watchdog").factory());
    private final Map<String, CachedRobots> robotsCache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CachedRobots> eldest) {
            return size() > MAX_CACHED_ROBOTS;
        }
    };

    public PageFetcher(UrlPolicy policy, EgressGuard guard, HostGate gate, Options options) {
        this.policy = policy;
        this.guard = guard;
        this.gate = gate;
        this.options = options;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(options.requestTimeout())
                .proxy(ProxySelector.of(guard.address()))
                .build();
    }

    public Page fetch(String url) {
        URI current = policy.validate(url);
        for (int hop = 0; hop <= options.maxRedirects(); hop++) {
            authorize(current);
            Response response = get(current, options.maxBytes(), true);
            if (isRedirect(response)) {
                current = redirectTarget(current, response.location());
                continue;
            }
            checkStatus(response.status(), response.challenged());
            checkContentType(response.contentType());
            return new Page(current, response.status(), response.contentType(), response.body());
        }
        throw new FetchException(Code.TOO_MANY_REDIRECTS, "The page redirected more than " + options.maxRedirects() + " times");
    }

    /** Address, robots.txt and politeness checks for one request. The renderer uses it before each navigation. */
    public void authorize(URI candidate) {
        URI uri = policy.validate(candidate.toString());
        guard.resolvePublic(uri.getHost(), UrlPolicy.effectivePort(uri.getScheme(), uri.getPort()));
        RobotsRules robots = robotsFor(uri);
        if (!robots.allows(uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()))) {
            throw new FetchException(Code.ROBOTS_DISALLOWED, "The site's robots.txt does not allow this page to be monitored");
        }
        Duration spacing = options.hostSpacing();
        if (robots.crawlDelay() != null && robots.crawlDelay().compareTo(spacing) > 0) {
            spacing = robots.crawlDelay().compareTo(MAX_CRAWL_DELAY) > 0 ? MAX_CRAWL_DELAY : robots.crawlDelay();
        }
        gate.acquire(uri.getHost(), spacing);
    }

    private RobotsRules robotsFor(URI uri) {
        String origin = uri.getScheme() + "://" + uri.getRawAuthority();
        synchronized (robotsCache) {
            CachedRobots cached = robotsCache.get(origin);
            if (cached != null && cached.expires().isAfter(Instant.now())) {
                return cached.rules();
            }
        }
        RobotsRules rules = loadRobots(URI.create(origin + "/robots.txt"));
        synchronized (robotsCache) {
            robotsCache.put(origin, new CachedRobots(rules, Instant.now().plus(ROBOTS_TTL)));
        }
        return rules;
    }

    private RobotsRules loadRobots(URI uri) {
        URI current = uri;
        for (int hop = 0; hop <= options.maxRedirects(); hop++) {
            Response response = get(current, MAX_ROBOTS_BYTES, false);
            if (isRedirect(response)) {
                current = redirectTarget(current, response.location());
                continue;
            }
            if (response.status() >= 500 || response.status() == 429) {
                // RFC 9309: an unreachable robots.txt means "assume disallowed". Retry later.
                throw new FetchException(Code.ROBOTS_UNAVAILABLE, "The site's robots.txt is temporarily unavailable");
            }
            return response.status() == 200
                    ? RobotsRules.parse(new String(response.body(), StandardCharsets.UTF_8), AGENT_TOKEN)
                    : RobotsRules.ALLOW_ALL;
        }
        return RobotsRules.ALLOW_ALL;
    }

    private Response get(URI uri, int maxBytes, boolean failWhenTooLarge) {
        // Checked here for a clear error; the guard repeats it on the address it actually connects to.
        guard.resolvePublic(uri.getHost(), UrlPolicy.effectivePort(uri.getScheme(), uri.getPort()));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(options.requestTimeout())
                .header("User-Agent", options.userAgent())
                .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.8")
                .header("Accept-Language", "en")
                .GET()
                .build();
        AtomicBoolean expired = new AtomicBoolean();
        ScheduledFuture<?> deadline = null;
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            InputStream raw = response.body();
            String refusal = response.headers().firstValue(EgressGuard.REPLY_HEADER).orElse(null);
            if (refusal != null) {
                raw.close();
                throw refusal.equals("403")
                        ? new FetchException(Code.BLOCKED_DESTINATION, "That host is not on the public internet")
                        : new FetchException(Code.CONNECTION_FAILED, "Could not connect to the site");
            }
            // The request timeout stops at the headers. This stops a server that drips its body.
            deadline = watchdog.schedule(() -> {
                expired.set(true);
                closeQuietly(raw);
            }, options.requestTimeout().toMillis(), TimeUnit.MILLISECONDS);
            boolean gzip = response.headers().firstValue("content-encoding").orElse("").strip().equalsIgnoreCase("gzip");
            byte[] body;
            try (InputStream in = gzip ? new GZIPInputStream(raw) : raw) {
                body = readLimited(in, maxBytes, failWhenTooLarge);
            }
            if (expired.get()) {
                throw new IOException("Deadline passed");
            }
            return new Response(response.statusCode(),
                    response.headers().firstValue("content-type").orElse(null),
                    response.headers().firstValue("location").orElse(null),
                    response.headers().firstValue("cf-mitigated").isPresent(),
                    body);
        } catch (HttpTimeoutException e) {
            throw new FetchException(Code.TIMEOUT, "The site did not respond in time", e);
        } catch (IOException e) {
            throw expired.get()
                    ? new FetchException(Code.TIMEOUT, "The site took too long to send the page", e)
                    : new FetchException(Code.CONNECTION_FAILED, "Could not connect to the site", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FetchException(Code.CONNECTION_FAILED, "The request was interrupted", e);
        } finally {
            if (deadline != null) {
                deadline.cancel(false);
            }
        }
    }

    private static byte[] readLimited(InputStream in, int maxBytes, boolean failWhenTooLarge) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) >= 0) {
            if (out.size() + n > maxBytes) {
                if (failWhenTooLarge) {
                    throw new FetchException(Code.RESPONSE_TOO_LARGE, "The page is larger than " + maxBytes / 1024 + " KB");
                }
                break;
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static boolean isRedirect(Response response) {
        return switch (response.status()) {
            case 301, 302, 303, 307, 308 -> response.location() != null;
            default -> false;
        };
    }

    private URI redirectTarget(URI current, String location) {
        try {
            return policy.validate(current.resolve(location.strip()).toString());
        } catch (IllegalArgumentException e) {
            throw new FetchException(Code.INVALID_URL, "The page redirected to an invalid address", e);
        }
    }

    /** Restrictions are respected, never worked around: a refusal ends the check. */
    public static void checkStatus(int status, boolean challenged) {
        if (challenged || status == 401 || status == 402 || status == 403 || status == 407 || status == 451) {
            throw new FetchException(Code.ACCESS_RESTRICTED, "The site restricts access to this page (HTTP " + status + ")");
        }
        if (status == 404 || status == 410) {
            throw new FetchException(Code.NOT_FOUND, "The page does not exist (HTTP " + status + ")");
        }
        if (status == 429) {
            throw new FetchException(Code.RATE_LIMITED, "The site asked us to slow down (HTTP 429)");
        }
        if (status >= 500) {
            throw new FetchException(Code.SERVER_ERROR, "The site returned an error (HTTP " + status + ")");
        }
        if (status != 200) {
            throw new FetchException(Code.HTTP_ERROR, "Unexpected response (HTTP " + status + ")");
        }
    }

    private static void checkContentType(String contentType) {
        String type = contentType == null ? "text/html" : contentType.split(";")[0].strip().toLowerCase(Locale.ROOT);
        if (!type.equals("text/html") && !type.equals("application/xhtml+xml") && !type.equals("text/plain")) {
            throw new FetchException(Code.UNSUPPORTED_CONTENT, "Only HTML and plain text pages can be monitored, not " + type);
        }
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // The reading thread sees the failure.
        }
    }

    @Override
    public void close() {
        watchdog.shutdownNow();
        client.shutdownNow();
    }
}
