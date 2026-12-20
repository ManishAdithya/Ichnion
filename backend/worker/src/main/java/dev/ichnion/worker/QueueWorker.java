package dev.ichnion.worker;

import dev.ichnion.common.Correlation;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Message;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Received;
import dev.ichnion.common.aws.MessageQueue.Type;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls the queues and runs handlers. A message is deleted only after its handler returns, so a crash or an
 * unexpected error makes SQS deliver it again and, after several tries, move it to the dead-letter queue.
 */
@Component
class QueueWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(QueueWorker.class);
    private static final Duration LONG_POLL = Duration.ofSeconds(10);

    private final MessageQueue queue;
    private final CheckProcessor checks;
    private final PreviewProcessor previews;
    private final Notifier notifier;
    private final EmailSender emails;
    private final Scheduler scheduler;
    private final Housekeeping housekeeping;
    private final IchnionProperties.Worker settings;
    private final MeterRegistry metrics;
    private final Map<Queue, AtomicInteger> depths = new EnumMap<>(Queue.class);
    private final List<Thread> pollers = new ArrayList<>();
    private ExecutorService handlers;
    private volatile boolean running;

    QueueWorker(MessageQueue queue, CheckProcessor checks, PreviewProcessor previews, Notifier notifier, EmailSender emails,
                Scheduler scheduler, Housekeeping housekeeping, IchnionProperties properties, MeterRegistry metrics) {
        this.queue = queue;
        this.checks = checks;
        this.previews = previews;
        this.notifier = notifier;
        this.emails = emails;
        this.scheduler = scheduler;
        this.housekeeping = housekeeping;
        this.settings = properties.worker();
        this.metrics = metrics;
        for (Queue q : Queue.values()) {
            depths.put(q, metrics.gauge("ichnion.queue.depth", Tags.of("queue", name(q)), new AtomicInteger()));
        }
    }

    @Override
    public void start() {
        running = true;
        handlers = Executors.newCachedThreadPool();
        for (Queue q : Queue.values()) {
            // A limit per queue means a burst of scheduled checks cannot starve previews or notifications.
            Semaphore permits = new Semaphore(settings.concurrency());
            pollers.add(Thread.ofPlatform().name("poll-" + name(q)).start(() -> poll(q, permits)));
        }
    }

    private void poll(Queue source, Semaphore permits) {
        while (running) {
            int held = 0;
            try {
                permits.acquire();
                held = 1;
                while (held < 10 && permits.tryAcquire()) {
                    held++;
                }
                for (Received received : queue.receive(source, held, LONG_POLL)) {
                    handlers.execute(() -> {
                        try {
                            handle(received);
                        } finally {
                            permits.release();
                        }
                    });
                    held--;
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                if (running) {
                    log.error("Polling {} failed; trying again shortly", source, e);
                    pause();
                }
            } finally {
                permits.release(held);
            }
        }
    }

    private void handle(Received received) {
        Message message = received.message();
        if (message == null) {
            return;
        }
        Correlation.run(message.correlationId(), () -> {
            try {
                dispatch(message, received.queue());
                queue.acknowledge(received);
            } catch (RuntimeException e) {
                metrics.counter("ichnion.messages.failed", "type", message.type().name().toLowerCase(Locale.ROOT)).increment();
                log.error("{} {} failed unexpectedly; SQS will deliver it again", message.type(), message.id(), e);
            }
        });
    }

    private void dispatch(Message message, Queue source) {
        switch (message.type()) {
            case TICK -> tick();
            case CHECK -> checks.process(message.id(), source);
            case PREVIEW -> previews.process(message.id());
            case CHANGE -> notifier.changeDetected(message.id(), message.correlationId());
            case EMAIL -> emails.send(message.id());
        }
    }

    private void tick() {
        scheduler.scheduleDue();
        housekeeping.sweep();
        housekeeping.cleanUp();
    }

    /** Stands in for EventBridge and the scheduler Lambda when running locally. The rest of the path is the same. */
    @Scheduled(fixedDelayString = "${ichnion.worker.local-tick-interval}", initialDelay = 5_000)
    void localTick() {
        if (settings.localTick() && running) {
            queue.send(Queue.JOBS, Type.TICK, null, Correlation.newId(), Duration.ZERO);
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void measureQueues() {
        for (Queue q : Queue.values()) {
            try {
                depths.get(q).set(queue.depth(q));
            } catch (RuntimeException e) {
                log.debug("Could not read the depth of {}", q, e);
            }
        }
    }

    private static String name(Queue queue) {
        return queue.name().toLowerCase(Locale.ROOT);
    }

    private static void pause() {
        try {
            TimeUnit.SECONDS.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Stops taking work and lets running handlers finish. Anything cut off is redelivered by SQS. */
    @Override
    public void stop() {
        running = false;
        pollers.forEach(Thread::interrupt);
        handlers.shutdown();
        try {
            if (!handlers.awaitTermination(90, TimeUnit.SECONDS)) {
                handlers.shutdownNow();
            }
        } catch (InterruptedException e) {
            handlers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
