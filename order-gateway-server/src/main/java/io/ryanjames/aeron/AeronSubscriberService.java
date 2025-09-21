package io.ryanjames.aeron;

import io.aeron.Aeron;
import io.aeron.CommonContext;
import io.aeron.FragmentAssembler;
import io.aeron.Subscription;
import io.aeron.logbuffer.FragmentHandler;
import org.agrona.concurrent.Agent;
import org.agrona.concurrent.AgentRunner;
import org.agrona.concurrent.BackoffIdleStrategy;
import org.agrona.concurrent.IdleStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AeronSubscriberService implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(AeronSubscriberService.class);

    private final IdleStrategy idleStrategy = new BackoffIdleStrategy(1, 10,
            java.util.concurrent.TimeUnit.MICROSECONDS.toNanos(1),
            java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(1));

    private final ConcurrentHashMap<Long, AgentRunner> runners = new ConcurrentHashMap<>();
    private final Map<Long, Subscription> subscriptions = new ConcurrentHashMap<>();

    private Aeron aeron;

    public void connect(String mediaDriverPath) {
        if (aeron != null) {
            throw new IllegalStateException("Already connected to Media Driver");
        }

        if (mediaDriverPath == null || mediaDriverPath.isBlank()) {
            throw new IllegalArgumentException("mediaDriverPath must be specified");
        }

        Aeron.Context ctx = new Aeron.Context()
                .aeronDirectoryName(mediaDriverPath)
                .driverTimeoutMs(CommonContext.DEFAULT_DRIVER_TIMEOUT_MS)
                .errorHandler(throwable -> LOGGER.error("Unhandled aeron error", throwable));

        aeron = Aeron.connect(ctx);
        LOGGER.info("Connected to Aeron MediaDriver at '{}'", mediaDriverPath);
    }

    public long addSubscriber(String channel, int streamId) {
        ensureConnected();

        Subscription subscriber = aeron.addSubscription(channel, streamId);

        FragmentHandler handler = (buffer, offset, length, header) ->
                LOGGER.info("received: {}", buffer.getStringAscii(offset));
        FragmentAssembler assembler = new FragmentAssembler(handler);

        AgentRunner runner = pollSubscriberAsAgent(subscriber, assembler, channel, streamId);
        long registrationId = subscriber.registrationId();

        subscriptions.put(registrationId, subscriber);
        runners.put(registrationId, runner);

        LOGGER.info("Subscriber created with channel '{}', streamId '{}' and registrationId '{}'",
                channel, streamId, registrationId);
        return registrationId;
    }

    public void removeSubscriber(long registrationId) {
        ensureConnected();

        Subscription subscription = subscriptions.remove(registrationId);
        if (subscription == null) {
            throw new IllegalArgumentException("Subscriber not found: " + registrationId);
        }

        AgentRunner agentRunner = runners.remove(subscription.registrationId());
        try {
            if (agentRunner != null) {
                agentRunner.close();
            }
        } catch (Exception e) {
            LOGGER.warn("Error while closing AgentRunner for registrationId '{}'", registrationId, e);
        }

        try {
            subscription.close();
        } catch (Exception e) {
            LOGGER.warn("Error while closing Subscription for registrationId '{}'", registrationId, e);
        }

        LOGGER.info("Subscriber removed: registrationId = '{}'", registrationId);
    }

    private AgentRunner pollSubscriberAsAgent(Subscription subscriber, FragmentHandler handler,
                                              String channel, int streamId) {
        Agent agent = new Agent() {
            @Override public int doWork() {
                return subscriber.poll(handler, 10);
            }
            @Override public String roleName() {
                return String.format("aeron-subscriber-%s-%s", channel, streamId);
            }
        };

        AgentRunner runner =
                new AgentRunner(idleStrategy, t -> LOGGER.error("Subscriber agent error", t), null, agent);
        AgentRunner.startOnThread(runner);
        return runner;
    }

    private void ensureConnected() {
        if (aeron == null) {
            throw new IllegalStateException("Aeron is not connected. Call connect() first.");
        }
    }

    @Override
    public void close() {
        runners.values().forEach(r -> {
            try {
                r.close();
            } catch (Exception e) {
                LOGGER.warn("Error closing AgentRunner", e);
            }
        });
        runners.clear();

        subscriptions.values().forEach(s -> {
            try {
                s.close();
            } catch (Exception e) {
                LOGGER.warn("Error closing Subscription {}", s.registrationId(), e);
            }
        });
        subscriptions.clear();

        if (aeron != null) {
            aeron.close();
            aeron = null;
        }
        LOGGER.info("Aeron subscriber service closed");
    }
}
