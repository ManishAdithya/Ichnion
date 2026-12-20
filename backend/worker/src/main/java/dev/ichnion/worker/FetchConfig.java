package dev.ichnion.worker;

import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.engine.ChangeClassifier;
import dev.ichnion.common.engine.ChangeDetector;
import dev.ichnion.common.engine.RuleBasedClassifier;
import dev.ichnion.common.net.EgressGuard;
import dev.ichnion.common.net.HostGate;
import dev.ichnion.common.net.HostResolver;
import dev.ichnion.common.net.PageFetcher;
import dev.ichnion.common.net.UrlPolicy;
import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class FetchConfig {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    /** A rendered page opens many connections, but no single one needs more than this. */
    private static final long MAX_BYTES_PER_CONNECTION = 20L * 1024 * 1024;

    static String userAgent(IchnionProperties properties) {
        return PageFetcher.AGENT_TOKEN + "/1.0 (+" + properties.baseUrl() + "/bot)";
    }

    @Bean
    HostResolver hostResolver() {
        return InetAddress::getAllByName;
    }

    @Bean
    EgressGuard egressGuard(UrlPolicy policy, HostResolver resolver, IchnionProperties properties) throws IOException {
        return new EgressGuard(policy, resolver, CONNECT_TIMEOUT_MS,
                (int) properties.fetch().timeout().toMillis(), MAX_BYTES_PER_CONNECTION);
    }

    @Bean
    PageFetcher pageFetcher(UrlPolicy policy, EgressGuard guard, HostGate gate, IchnionProperties properties) {
        IchnionProperties.Fetch fetch = properties.fetch();
        return new PageFetcher(policy, guard, gate, new PageFetcher.Options(userAgent(properties), fetch.timeout(),
                fetch.maxBytes(), fetch.maxRedirects(), fetch.hostSpacing()));
    }

    @Bean
    RuleBasedClassifier ruleBasedClassifier() {
        return new RuleBasedClassifier();
    }

    /** Any other {@link ChangeClassifier} bean is picked up here. */
    @Bean
    ChangeDetector changeDetector(List<ChangeClassifier> classifiers) {
        return new ChangeDetector(classifiers);
    }
}
