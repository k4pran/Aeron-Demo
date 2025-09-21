package io.ryanjames.aeron;

import io.aeron.Aeron;
import io.aeron.CommonContext;
import io.aeron.ConcurrentPublication;
import org.agrona.ExpandableArrayBuffer;
import org.agrona.MutableDirectBuffer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AeronClient implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(AeronClient.class);

    private final MutableDirectBuffer reusableSendBuffer = new ExpandableArrayBuffer();
    private final Map<Long, ConcurrentPublication> publications = new ConcurrentHashMap<>();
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
        LOGGER.info("Connected to aeron Media Driver at '{}'", mediaDriverPath);
    }

    public long addPublication(String channel, int streamId) {
        if (aeron == null) {
            throw new IllegalStateException("Aeron not initialized. Hint: ensure connect() has been called first");
        }
        ConcurrentPublication concurrentPublication = aeron.addPublication(channel, streamId);
        long registrationId = concurrentPublication.registrationId();
        publications.put(registrationId, concurrentPublication);

        LOGGER.info("Publication '{}' created with channel '{}', streamId '{}'",
                registrationId, channel, streamId);
        return registrationId;
    }

    public void removePublication(long registrationId) {
        ensureConnected();
        ConcurrentPublication publication = publications.remove(registrationId);
        if (publication == null) {
            throw new IllegalArgumentException("Publication not found: " + registrationId);
        }
        try {
            publication.close();
        } finally {
            LOGGER.info("Publication removed: {}", registrationId);
        }
    }

    public void sendMessage(long registrationId, String message) {
        ensureConnected();

        if (message == null) {
            message = "";
        }

        ConcurrentPublication publication = publications.get(registrationId);
        if (publication == null) {
            throw new IllegalArgumentException("Publication not found: " + registrationId);
        }

        int encodedLen = reusableSendBuffer.putStringAscii(0, message);
        long result = publication.offer(reusableSendBuffer, 0, encodedLen);

        if (result < 0) {
            LOGGER.warn("Publication failed to offer with result '{}' for registration id '{}': {}"
                    , result, registrationId, message);
            return;
        }
        LOGGER.info("Message sent from {}: {}", registrationId, message);
    }

    private void ensureConnected() {
        if (aeron == null) {
            throw new IllegalStateException("Aeron is not connected. Call connect() first.");
        }
    }

    @Override
    public void close() {
        publications.values().forEach(p -> {
            try {
                p.close();
            } catch (Exception e) {
                LOGGER.warn("Error closing publication {}: {}", p.registrationId(), e.toString());
            }
        });
        publications.clear();
        if (aeron != null) {
            aeron.close();
            aeron = null;
        }
        LOGGER.info("Aeron client closed");
    }
}
