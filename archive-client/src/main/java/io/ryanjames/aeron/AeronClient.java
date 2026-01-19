package io.ryanjames.aeron;

import io.aeron.archive.client.AeronArchive;
import io.aeron.archive.client.RecordingSignalConsumer;
import io.aeron.archive.client.ReplayParams;
import io.aeron.archive.codecs.RecordingSignal;
import io.aeron.archive.codecs.SourceLocation;
import org.agrona.concurrent.BackoffIdleStrategy;
import org.agrona.concurrent.IdleStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AeronClient implements AutoCloseable, RecordingSignalConsumer {

    private static final Logger LOGGER = LoggerFactory.getLogger(AeronClient.class);

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private AeronArchive archiveClient;

    IdleStrategy idle = new BackoffIdleStrategy(
            1, 1,     // max spins/yields
            1_000_000, 1_000_000_000   // min/max parks (ns) -- start with 1ms, max out at 1s
    );

    public synchronized void connect(String mediaDriverPath, String controlRequestChannel,
                                     String recordingEventsChannel,
                                     String controlResponseChannel) {
        AeronArchive.Context aeronContext = new AeronArchive.Context()
                .aeronDirectoryName(mediaDriverPath)
                .controlRequestChannel(controlRequestChannel)
                .recordingEventsChannel(recordingEventsChannel)
                .controlResponseChannel(controlResponseChannel)
                .recordingSignalConsumer(this);

        if (archiveClient != null) {
            LOGGER.warn("Aeron Archive Client already running — closing existing instance before starting a new one");
            close();
        }

        try {
            archiveClient = AeronArchive.connect(aeronContext);
            LOGGER.info("Aeron Archive Client started (aeronDir={}, controlChannel={}, recordingEventsChannel={})", mediaDriverPath,
                    controlRequestChannel, recordingEventsChannel);
        } catch (Exception e) {
            LOGGER.error("Failed to launch Aeron Archive Client", e);
            throw new IllegalStateException("Unable to start Aeron Archive Client", e);
        }

        executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                int work = archiveClient.pollForRecordingSignals();
                idle.idle(work);
            }
        });
    }

    public long startRecording(String channel, int streamId) {
        long subscriptionId = archiveClient.startRecording(channel, streamId, SourceLocation.LOCAL);
        LOGGER.info("Started recording subscriptionId={} channel='{}' streamId={}", subscriptionId, channel, streamId);
        return subscriptionId;
    }

    public void replay(long recordingId, String channel, int streamId) {
        long replaySessionId = archiveClient.startReplay(recordingId, channel, streamId, new ReplayParams());
        LOGGER.info("Started replay of recordingId={} to channel='{}' streamId={} and replaySessionId: {}", recordingId, channel, streamId,
                replaySessionId);
    }

    public void poll() {
        if (isRunning()) {
            archiveClient.pollForRecordingSignals();
        }
    }

    public boolean isRunning() {
        return archiveClient != null;
    }

    public synchronized void close() {
        if (archiveClient == null) {
            LOGGER.debug("close() called but Aeron Archive Client is not running");
            return;
        }

        try {
            archiveClient.close();
            LOGGER.info("Aeron Archive Client closed");
        } catch (Exception e) {
            LOGGER.warn("Exception while closing Aeron Archive Client", e);
        } finally {
            archiveClient = null;
        }
    }

    @Override
    public void onSignal(long controlSessionId, long correlationId, long recordingId, long subscriptionId, long position, RecordingSignal signal) {
        LOGGER.info("Received recording signal: controlSessionId={}, correlationId={}, recordingId={}, subscriptionId={}, position={}, signal={}",
                controlSessionId, correlationId, recordingId, subscriptionId, position, signal);
    }
}
