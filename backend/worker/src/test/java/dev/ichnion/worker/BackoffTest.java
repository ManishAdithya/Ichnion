package dev.ichnion.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class BackoffTest {

    @Test
    void doublesEachAttemptAndAddsBoundedJitter() {
        Duration base = Duration.ofSeconds(30);
        assertThat(CheckProcessor.backoff(base, 1, 0)).isEqualTo(Duration.ofSeconds(30));
        assertThat(CheckProcessor.backoff(base, 2, 0)).isEqualTo(Duration.ofSeconds(60));
        assertThat(CheckProcessor.backoff(base, 3, 0)).isEqualTo(Duration.ofSeconds(120));
        assertThat(CheckProcessor.backoff(base, 1, 0.999)).isLessThan(Duration.ofSeconds(45));
        assertThat(CheckProcessor.backoff(base, 500, 1)).isPositive();
    }
}
