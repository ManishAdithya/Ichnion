package dev.ichnion.common.testing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/** PostgreSQL and LocalStack, started once per test run and shared by every test class in a module. */
public final class Backend {

    public static final String FROM = "no-reply@ichnion.test";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final LocalStackContainer LOCALSTACK = new LocalStackContainer(DockerImageName.parse("localstack/localstack:4.14.0"))
            .withServices("s3", "sqs", "ses").withEnv("EAGER_SERVICE_LOADING", "1");
    private static final Map<String, String> PROPERTIES;

    static {
        Thread postgres = Thread.ofVirtual().start(POSTGRES::start);
        LOCALSTACK.start();
        try {
            postgres.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        System.setProperty("aws.accessKeyId", LOCALSTACK.getAccessKey());
        System.setProperty("aws.secretAccessKey", LOCALSTACK.getSecretKey());
        URI endpoint = LOCALSTACK.getEndpoint();
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey()));
        Region region = Region.of(LOCALSTACK.getRegion());
        try (S3Client s3 = S3Client.builder().endpointOverride(endpoint).credentialsProvider(credentials).region(region)
                .httpClientBuilder(UrlConnectionHttpClient.builder()).forcePathStyle(true).build();
             SesClient ses = SesClient.builder().endpointOverride(endpoint).credentialsProvider(credentials).region(region)
                     .httpClientBuilder(UrlConnectionHttpClient.builder()).build();
             SqsClient sqs = SqsClient.builder().endpointOverride(endpoint).credentialsProvider(credentials).region(region)
                     .httpClientBuilder(UrlConnectionHttpClient.builder()).build()) {
            s3.createBucket(b -> b.bucket("snapshots"));
            ses.verifyEmailIdentity(r -> r.emailAddress(FROM));
            PROPERTIES = Map.ofEntries(
                    Map.entry("spring.datasource.url", POSTGRES.getJdbcUrl()),
                    Map.entry("spring.datasource.username", POSTGRES.getUsername()),
                    Map.entry("spring.datasource.password", POSTGRES.getPassword()),
                    Map.entry("ichnion.aws.endpoint", endpoint.toString()),
                    Map.entry("ichnion.aws.region", region.id()),
                    Map.entry("ichnion.aws.bucket", "snapshots"),
                    Map.entry("ichnion.aws.email-from", FROM),
                    Map.entry("ichnion.aws.jobs-queue-url", queue(sqs, "jobs")),
                    Map.entry("ichnion.aws.interactive-queue-url", queue(sqs, "interactive")),
                    Map.entry("ichnion.aws.events-queue-url", queue(sqs, "events")),
                    Map.entry("logging.structured.format.console", ""));
        }
    }

    private Backend() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        PROPERTIES.forEach((key, value) -> registry.add(key, () -> value));
    }

    /** Text of every email SES accepted for an address, oldest first. */
    public static List<String> emailsTo(String address) {
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(LOCALSTACK.getEndpoint().resolve("/_aws/ses")).build(), HttpResponse.BodyHandlers.ofString());
            List<String> found = new ArrayList<>();
            for (JsonNode message : new JsonMapper().readTree(response.body()).path("messages")) {
                if (message.path("Destination").path("ToAddresses").toString().contains("\"" + address + "\"")) {
                    found.add(message.path("Subject").asString() + "\n" + message.path("Body").path("text_part").asString());
                }
            }
            return found;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String queue(SqsClient sqs, String name) {
        return sqs.createQueue(q -> q.queueName(name).attributes(Map.of(QueueAttributeName.VISIBILITY_TIMEOUT, "60"))).queueUrl();
    }
}
