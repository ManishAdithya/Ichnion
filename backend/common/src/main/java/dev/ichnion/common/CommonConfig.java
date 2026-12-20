package dev.ichnion.common;

import dev.ichnion.common.aws.S3SnapshotStore;
import dev.ichnion.common.aws.SesMailer;
import dev.ichnion.common.model.Repositories;
import dev.ichnion.common.net.UrlPolicy;
import dev.ichnion.common.service.DiskSnapshotStore;
import dev.ichnion.common.service.Mailer;
import dev.ichnion.common.service.SmtpMailer;
import dev.ichnion.common.service.SnapshotStore;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.core.client.builder.SdkSyncClientBuilder;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.sqs.SqsClient;

/** Beans shared by the API and the worker. Credentials always come from the default AWS provider chain. */
@Configuration
@ComponentScan
@EntityScan
@EnableJpaRepositories(basePackageClasses = Repositories.class, considerNestedRepositories = true)
@EnableConfigurationProperties(IchnionProperties.class)
public class CommonConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    UrlPolicy urlPolicy(IchnionProperties properties, Environment environment) {
        if (!properties.fetch().trustedHosts().isEmpty() && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("ichnion.fetch.trusted-hosts disables SSRF checks and is not allowed in prod");
        }
        return new UrlPolicy(properties.fetch().trustedHosts());
    }

    @Bean
    S3Client s3Client(IchnionProperties properties) {
        return configure(S3Client.builder(), properties).forcePathStyle(hasEndpoint(properties)).build();
    }

    @Bean
    SqsClient sqsClient(IchnionProperties properties) {
        return configure(SqsClient.builder(), properties).build();
    }

    @Bean
    SnapshotStore snapshotStore(S3Client s3, IchnionProperties properties) {
        return isSet(properties.storageDirectory()) ? new DiskSnapshotStore(Path.of(properties.storageDirectory()))
                : new S3SnapshotStore(s3, properties.aws().bucket());
    }

    @Bean
    Mailer mailer(SesClient ses, IchnionProperties properties) {
        return isSet(properties.smtp().host()) ? new SmtpMailer(properties.smtp(), properties.aws().emailFrom())
                : new SesMailer(ses, properties.aws().emailFrom());
    }

    @Bean
    SesClient sesClient(IchnionProperties properties) {
        // No SDK retries: a lost response could mean the email was accepted. EmailSender decides what is safe to repeat.
        return configure(SesClient.builder(), properties)
                .overrideConfiguration(c -> c.retryStrategy(r -> r.maxAttempts(1)).apiCallTimeout(Duration.ofSeconds(15)))
                .build();
    }

    private static <B extends AwsClientBuilder<B, ?> & SdkSyncClientBuilder<B, ?>> B configure(B builder, IchnionProperties p) {
        builder.region(Region.of(p.aws().region()))
                .httpClientBuilder(UrlConnectionHttpClient.builder().socketTimeout(Duration.ofSeconds(30)));
        if (hasEndpoint(p)) {
            builder.endpointOverride(URI.create(p.aws().endpoint()));
        }
        return builder;
    }

    private static boolean hasEndpoint(IchnionProperties p) {
        return isSet(p.aws().endpoint());
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }
}
