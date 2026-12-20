package dev.ichnion.common.aws;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import dev.ichnion.common.Correlation;
import dev.ichnion.common.IchnionProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/** Sends and receives work over SQS. Bodies carry only ids; the database holds the state. */
@Component
public class MessageQueue {

    private static final Logger log = LoggerFactory.getLogger(MessageQueue.class);
    private static final Duration MAX_DELAY = Duration.ofMinutes(15);

    /** INTERACTIVE is separate so a person waiting on a preview is not stuck behind scheduled work. */
    public enum Queue { JOBS, INTERACTIVE, EVENTS }

    public enum Type { TICK, CHECK, PREVIEW, CHANGE, EMAIL }

    public record Message(Type type, UUID id, String correlationId) {
    }

    /** @param message null when the body could not be read */
    public record Received(Queue queue, Message message, String receipt) {
    }

    private final SqsClient sqs;
    private final JsonMapper json;
    private final IchnionProperties.Aws aws;

    public MessageQueue(SqsClient sqs, JsonMapper json, IchnionProperties properties) {
        this.sqs = sqs;
        this.json = json;
        this.aws = properties.aws();
    }

    public void send(Queue queue, Type type, UUID id, String correlationId, Duration delay) {
        Duration capped = delay.compareTo(MAX_DELAY) > 0 ? MAX_DELAY : delay;
        String body = json.writeValueAsString(new Message(type, id, correlationId));
        sqs.sendMessage(r -> r.queueUrl(url(queue)).messageBody(body).delaySeconds((int) capped.toSeconds()));
    }

    public List<Received> receive(Queue queue, int max, Duration wait) {
        var response = sqs.receiveMessage(r -> r.queueUrl(url(queue)).maxNumberOfMessages(Math.min(10, max))
                .waitTimeSeconds((int) wait.toSeconds()));
        List<Received> messages = new ArrayList<>();
        for (var raw : response.messages()) {
            Message message = null;
            try {
                Message parsed = json.readValue(raw.body(), Message.class);
                if (parsed.type() != null) {
                    message = parsed.correlationId() != null ? parsed
                            : new Message(parsed.type(), parsed.id(), Correlation.newId());
                }
            } catch (JacksonException e) {
                // Left on the queue, so it ends up in the dead-letter queue where someone can look at it.
                log.error("Unreadable message {} on {}", raw.messageId(), queue);
            }
            messages.add(new Received(queue, message, raw.receiptHandle()));
        }
        return messages;
    }

    public void acknowledge(Received received) {
        sqs.deleteMessage(r -> r.queueUrl(url(received.queue())).receiptHandle(received.receipt()));
    }

    /** Messages waiting, approximately. */
    public int depth(Queue queue) {
        return Integer.parseInt(sqs.getQueueAttributes(r -> r.queueUrl(url(queue))
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES))
                .attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES));
    }

    private String url(Queue queue) {
        return switch (queue) {
            case JOBS -> aws.jobsQueueUrl();
            case INTERACTIVE -> aws.interactiveQueueUrl();
            case EVENTS -> aws.eventsQueueUrl();
        };
    }
}
