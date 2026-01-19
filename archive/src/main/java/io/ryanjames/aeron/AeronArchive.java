package io.ryanjames.aeron;

import io.aeron.archive.Archive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AeronArchive implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(AeronArchive.class);

    private Archive aeronArchive;

    public synchronized void startArchive(String mediaDriverPath, String controlChannel, String recordingEventsChannel) {
        Archive.Context aeronContext = new Archive.Context()
                .aeronDirectoryName(mediaDriverPath)
                .controlChannel(controlChannel)
                .recordingEventsChannel(recordingEventsChannel)
                .replicationChannel("aeron:udp?endpoint=localhost:0")
                .recordingEventsEnabled(true);

        if (aeronArchive != null) {
            LOGGER.warn("Aeron Archive already running — closing existing instance before starting a new one");
            close();
        }

        try {
            aeronArchive = Archive.launch(aeronContext);
            LOGGER.info("Aeron Archive started (aeronDir={}, controlChannel={}, recordingEventsChannel={})", mediaDriverPath,
                    controlChannel, recordingEventsChannel);
        } catch (Exception e) {
            LOGGER.error("Failed to launch Aeron Archive", e);
            throw new IllegalStateException("Unable to start Aeron Archive", e);
        }
    }

    public boolean isRunning() {
        return aeronArchive != null;
    }

    public synchronized void close() {
        if (aeronArchive == null) {
            LOGGER.debug("close() called but Aeron Archive is not running");
            return;
        }

        try {
            aeronArchive.close();
            LOGGER.info("Aeron Archive closed");
        } catch (Exception e) {
            LOGGER.warn("Exception while closing Aeron Archive", e);
        } finally {
            aeronArchive = null;
        }
    }
}
