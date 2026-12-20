package dev.ichnion.worker;

import dev.ichnion.common.engine.ContentExtractor;
import dev.ichnion.common.engine.ExtractedContent;
import dev.ichnion.common.net.PageFetcher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Retrieves a page the way the monitor asks for and extracts its content. */
@Component
class PageReader {

    record Read(PageFetcher.Page page, ExtractedContent content, Duration fetchTime) {
    }

    private final PageFetcher fetcher;
    private final BrowserRenderer renderer;
    private final ContentExtractor extractor = new ContentExtractor();
    private final Timer plainTimer;
    private final Timer browserTimer;

    PageReader(PageFetcher fetcher, BrowserRenderer renderer, MeterRegistry metrics) {
        this.fetcher = fetcher;
        this.renderer = renderer;
        this.plainTimer = metrics.timer("ichnion.fetch.duration", "mode", "http");
        this.browserTimer = metrics.timer("ichnion.fetch.duration", "mode", "browser");
    }

    Read read(String url, String cssSelector, boolean renderJs) {
        long start = System.nanoTime();
        PageFetcher.Page page;
        try {
            page = renderJs ? renderer.render(url) : fetcher.fetch(url);
        } finally {
            (renderJs ? browserTimer : plainTimer).record(Duration.ofNanos(System.nanoTime() - start));
        }
        Duration fetchTime = Duration.ofNanos(System.nanoTime() - start);
        return new Read(page, extractor.extract(page.body(), page.contentType(), page.finalUrl().toString(), cssSelector), fetchTime);
    }
}
