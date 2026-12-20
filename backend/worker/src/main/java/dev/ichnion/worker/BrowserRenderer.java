package dev.ichnion.worker;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.Proxy;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.net.EgressGuard;
import dev.ichnion.common.net.FetchException;
import dev.ichnion.common.net.FetchException.Code;
import dev.ichnion.common.net.PageFetcher;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Loads a page in headless Chromium for sites that build their content with JavaScript.
 *
 * <p>The browser's only route to the network is the egress guard, so sub-resources, redirects and scripts are held
 * to the same address rules as a plain fetch. A fresh browser is used for each page and nothing is kept between them.
 */
@Component
class BrowserRenderer {

    private static final Set<String> SKIPPED_RESOURCES = Set.of("image", "media", "font");
    private static final int SETTLE_MS = 5_000;

    private final EgressGuard guard;
    private final PageFetcher fetcher;
    private final IchnionProperties properties;
    /** One browser at a time: Chromium is by far the largest memory user in the worker. */
    private final Semaphore slot = new Semaphore(1);

    BrowserRenderer(EgressGuard guard, PageFetcher fetcher, IchnionProperties properties) {
        this.guard = guard;
        this.fetcher = fetcher;
        this.properties = properties;
    }

    PageFetcher.Page render(String url) {
        if (!properties.fetch().renderEnabled()) {
            throw new FetchException(Code.RENDER_UNAVAILABLE, "JavaScript rendering is not enabled on this server");
        }
        URI uri = URI.create(url);
        fetcher.authorize(uri);
        slot.acquireUninterruptibly();
        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(launchOptions());
             BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                     .setUserAgent(FetchConfig.userAgent(properties))
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                     .setAcceptDownloads(false))) {
            return load(context, uri);
        } catch (TimeoutError e) {
            throw new FetchException(Code.TIMEOUT, "The page did not finish loading in time", e);
        } catch (PlaywrightException e) {
            throw new FetchException(Code.RENDER_FAILED, "The page could not be rendered", e);
        } finally {
            slot.release();
        }
    }

    private PageFetcher.Page load(BrowserContext context, URI uri) {
        AtomicReference<FetchException> refusal = new AtomicReference<>();
        context.route("**/*", route -> {
            Request request = route.request();
            boolean navigation = request.isNavigationRequest() && request.frame().parentFrame() == null;
            if (navigation && !request.url().equals(uri.toString())) {
                try {
                    fetcher.authorize(URI.create(request.url()));
                } catch (FetchException e) {
                    refusal.set(e);
                    route.abort();
                    return;
                } catch (IllegalArgumentException e) {
                    route.abort();
                    return;
                }
            }
            // Read-only: a monitor must never submit anything.
            if (SKIPPED_RESOURCES.contains(request.resourceType()) || !request.method().equals("GET")) {
                route.abort();
            } else {
                route.resume();
            }
        });
        Page page = context.newPage();
        int timeout = (int) properties.fetch().timeout().toMillis();
        page.setDefaultTimeout(timeout);
        Response response = page.navigate(uri.toString());
        try {
            page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(SETTLE_MS));
        } catch (TimeoutError e) {
            // Pages that poll never go idle. What has rendered by now is what we read.
        }
        if (refusal.get() != null) {
            throw refusal.get();
        }
        if (response == null) {
            throw new FetchException(Code.RENDER_FAILED, "The page returned no response");
        }
        PageFetcher.checkStatus(response.status(), response.headers().containsKey("cf-mitigated"));
        URI finalUrl = URI.create(page.url());
        if (!finalUrl.equals(uri)) {
            // Server redirects are followed inside Chromium, so check where it ended up before using the content.
            fetcher.authorize(finalUrl);
        }
        byte[] html = page.content().getBytes(StandardCharsets.UTF_8);
        if (html.length > properties.fetch().maxBytes()) {
            throw new FetchException(Code.RESPONSE_TOO_LARGE, "The rendered page is too large");
        }
        return new PageFetcher.Page(finalUrl, response.status(), "text/html; charset=utf-8", html);
    }

    private BrowserType.LaunchOptions launchOptions() {
        return new BrowserType.LaunchOptions()
                .setHeadless(true)
                .setTimeout(30_000)
                // "<-loopback>" removes Chromium's default exemption for localhost.
                .setProxy(new Proxy("http://127.0.0.1:" + guard.address().getPort()).setBypass("<-loopback>"))
                .setArgs(List.of("--disable-quic", "--dns-prefetch-disable",
                        "--force-webrtc-ip-handling-policy=disable_non_proxied_udp"));
    }
}
