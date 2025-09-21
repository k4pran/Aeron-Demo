package io.ryanjames.aeron;

import io.aeron.driver.MediaDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MediaDriverRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(MediaDriverRunner.class);
    private static final long DRIVER_TIMEOUT_MS = 1000;
    private MediaDriver mediaDriver;

    public void start(String mediaDriverDir) {
        if (mediaDriver != null) {
            throw new IllegalStateException("MediaDriver already running");
        }
        if (mediaDriverDir == null || mediaDriverDir.isBlank()) {
            throw new IllegalArgumentException("mediaDriverDir is required");
        }
        try {
            MediaDriver.Context ctx = new MediaDriver.Context()
                    .aeronDirectoryName(mediaDriverDir)
                    .driverTimeoutMs(DRIVER_TIMEOUT_MS);

            mediaDriver = MediaDriver.launch(ctx);
            LOGGER.info("MediaDriver launched.");
        } catch (Exception e) {
            throw new RuntimeException("Failed to start MediaDriver", e);
        }
    }


    public void stop() {
        if (mediaDriver == null) {
            throw new IllegalStateException("MediaDriver not started or already stopped");
        }
        try {
            mediaDriver.close();
        } finally {
            mediaDriver = null;
        }
    }

    public boolean isRunning() {
        return mediaDriver != null;
    }
}
