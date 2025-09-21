package io.ryanjames.aeron;

import io.aeron.driver.MediaDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MediaDriverRunner implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(MediaDriverRunner.class);

    private MediaDriver mediaDriver;

    public void startMediaDriver() {
        if (mediaDriver != null) {
            throw new IllegalStateException("MediaDriver already running");
        }
        mediaDriver = MediaDriver.launchEmbedded();
        LOGGER.info("MediaDriver launched at directory '{}'", mediaDriver.aeronDirectoryName());
        mediaDriver.aeronDirectoryName();
    }

    public String getMediaDriverDir() {
        if (mediaDriver == null) {
            throw new IllegalStateException("MediaDriver not started");
        }
        return mediaDriver.aeronDirectoryName();
    }

    public boolean isRunning() {
        return mediaDriver != null;
    }

    @Override
    public void close() {
        mediaDriver.close();
        mediaDriver = null;
    }
}
