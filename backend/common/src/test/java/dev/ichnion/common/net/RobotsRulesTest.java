package dev.ichnion.common.net;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class RobotsRulesTest {

    @Test
    void longestMatchWinsAndAllowBreaksTies() {
        RobotsRules rules = RobotsRules.parse("""
                User-agent: *
                Disallow: /jobs
                Allow: /jobs/public
                Disallow: /tie
                Allow: /tie
                """, "IchnionBot");
        assertThat(rules.allows("/")).isTrue();
        assertThat(rules.allows("/jobs/internal")).isFalse();
        assertThat(rules.allows("/jobs/public/1")).isTrue();
        assertThat(rules.allows("/tie")).isTrue();
    }

    @Test
    void ourOwnGroupReplacesTheWildcardGroup() {
        RobotsRules rules = RobotsRules.parse("""
                User-agent: *
                Disallow: /
                User-agent: otherbot
                User-agent: ichnionbot   # us
                Disallow: /private
                Crawl-delay: 5
                """, "IchnionBot");
        assertThat(rules.allows("/open")).isTrue();
        assertThat(rules.allows("/private/x")).isFalse();
        assertThat(rules.crawlDelay()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void supportsWildcardsAndEndAnchors() {
        RobotsRules rules = RobotsRules.parse("User-agent: *\nDisallow: /*.pdf$\nDisallow: /a*/edit\n", "IchnionBot");
        assertThat(rules.allows("/file.pdf")).isFalse();
        assertThat(rules.allows("/file.pdf?x=1")).isTrue();
        assertThat(rules.allows("/abc/edit/1")).isFalse();
        assertThat(rules.allows("/b/edit")).isTrue();
    }

    @Test
    void emptyDisallowAllowsEverything() {
        assertThat(RobotsRules.parse("User-agent: *\nDisallow:\n", "IchnionBot").allows("/x")).isTrue();
    }

    @Test
    @Timeout(2)
    void hostilePatternsCannotStallMatching() {
        RobotsRules rules = RobotsRules.parse("User-agent: *\nDisallow: /" + "*a".repeat(2000) + "$\n", "IchnionBot");
        assertThat(rules.allows("/" + "a".repeat(2000) + "b")).isTrue();
    }
}
