package dev.ichnion.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** @param storageDirectory when set, snapshots are kept there instead of in S3 */
@Validated
@ConfigurationProperties("ichnion")
public record IchnionProperties(@NotBlank String baseUrl, @Valid @NotNull Aws aws, @Valid @DefaultValue Fetch fetch,
                                @Valid @DefaultValue Limits limits, @Valid @DefaultValue Worker worker,
                                @DefaultValue Set<String> adminEmails, String storageDirectory, @Valid @DefaultValue Smtp smtp) {

    public enum SmtpSecurity { STARTTLS, TLS, NONE }

    /** @param host when set, email goes through this server instead of Amazon SES */
    public record Smtp(String host, @DefaultValue("587") int port, String username, String password,
                       @DefaultValue("STARTTLS") SmtpSecurity security) {
    }

    /** @param endpoint set only for LocalStack */
    public record Aws(@NotBlank String region, String endpoint, @NotBlank String bucket, @NotBlank String jobsQueueUrl,
                      @NotBlank String interactiveQueueUrl, @NotBlank String eventsQueueUrl, @NotBlank String emailFrom) {
    }

    /** @param trustedHosts "host:port" fixture sites that skip address checks. Refused under the prod profile. */
    public record Fetch(@DefaultValue("20s") Duration timeout, @DefaultValue("2097152") @Max(10_485_760) int maxBytes,
                        @DefaultValue("5") @Max(10) int maxRedirects, @DefaultValue("2s") Duration hostSpacing,
                        @DefaultValue Set<String> trustedHosts, @DefaultValue("false") boolean renderEnabled) {
    }

    public record Limits(@DefaultValue("25") @Min(1) int monitorsPerUser, @DefaultValue("10") int manualChecksPerHour,
                         @DefaultValue("30") int previewsPerHour, @DefaultValue("300") int requestsPerMinute,
                         @DefaultValue("20") int collectionsPerUser) {
    }

    public record Worker(@DefaultValue("4") @Min(1) int concurrency, @DefaultValue("4") @Min(1) int maxAttempts,
                         @DefaultValue("30s") Duration retryBase, @DefaultValue("5") int suspendAfterFailures,
                         @DefaultValue("false") boolean localTick, @DefaultValue("1m") Duration localTickInterval) {
    }
}
