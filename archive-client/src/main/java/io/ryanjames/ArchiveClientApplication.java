package io.ryanjames;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.openapi.*;
import io.javalin.openapi.plugin.OpenApiPlugin;
import io.javalin.openapi.plugin.redoc.ReDocPlugin;
import io.javalin.openapi.plugin.swagger.SwaggerPlugin;
import io.ryanjames.aeron.AeronClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

public class ArchiveClientApplication {

    private static final Logger LOGGER = LoggerFactory.getLogger(ArchiveClientApplication.class);

    private static final int SERVICE_PORT = 7004;
    private static AeronClient aeronClient;

    public static void main(String[] args) {
        aeronClient = new AeronClient();

        Javalin app = Javalin.create(config -> {
            config.registerPlugin(new OpenApiPlugin(pluginConfig -> {
                pluginConfig.withDefinitionConfiguration((version, definition) -> {
                    definition.withInfo(info -> info.setTitle("Aeron Archive Client Service"));
                });
            }));
            config.registerPlugin(new SwaggerPlugin());
            config.registerPlugin(new ReDocPlugin());
        });

        app.exception(IllegalArgumentException.class, (e, ctx) ->
                ctx.status(HttpStatus.BAD_REQUEST).result(e.getMessage()));
        app.exception(IllegalStateException.class, (e, ctx) ->
                ctx.status(HttpStatus.CONFLICT).result(e.getMessage()));
        app.exception(Exception.class, (e, ctx) -> {
            LOGGER.error("Unhandled error", e);
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result("Internal server error: " + e.getMessage());
        });

        app.post("/archive/client/connect", ArchiveClientApplication::connect);
        app.post("/archive/client/record", ArchiveClientApplication::record);
        app.post("/archive/client/replay", ArchiveClientApplication::replay);
        app.post("/archive/client/poll", ArchiveClientApplication::poll);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (aeronClient != null) {
                try {
                    aeronClient.close();
                } catch (Exception e) {
                    LOGGER.warn("Error stopping Aeron client on shutdown", e);
                }
            }
        }));

        app.start(SERVICE_PORT);

        LOGGER.info("Redoc docs served at http://localhost:{}/redoc", SERVICE_PORT);
        LOGGER.info("Swagger UI served at http://localhost:{}/swagger", SERVICE_PORT);
    }

    @OpenApi(
            path = "archive/client/connect",
            methods = HttpMethod.POST,
            summary = "Start the Aeron Client",
            queryParams = {
                    @OpenApiParam(name = "dir", required = true, description = "Aeron directory path", example = "../aeron"),
                    @OpenApiParam(name = "controlRequestChannel", required = true, description = "Control request channel", example = "aeron:udp?endpoint=localhost:4400"),
                    @OpenApiParam(name = "recordingEventsChannel", required = true, description = "Recording events channel", example = "aeron:udp?control-mode=dynamic|control=localhost:4401"),
                    @OpenApiParam(name = "controlResponseChannel", required = true, description = "Control response channel", example = "aeron:udp?endpoint=localhost:0")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void connect(Context ctx) {
        String dir = ctx.queryParamAsClass("dir", String.class)
                .check(s -> !s.isBlank(), "dir is required").get();
        String controlRequestChannel = ctx.queryParamAsClass("controlRequestChannel", String.class)
                .check(s -> !s.isBlank(), "controlRequestChannel is required").get();
        String recordingEventsChannel = ctx.queryParamAsClass("recordingEventsChannel", String.class)
                .check(s -> !s.isBlank(), "recordingEventsChannel is required").get();
        String controlResponseChannel = ctx.queryParamAsClass("controlResponseChannel", String.class)
                .check(s -> !s.isBlank(), "controlResponseChannel is required").get();
        aeronClient.connect(dir, controlRequestChannel, recordingEventsChannel, controlResponseChannel);
        ctx.status(HttpStatus.OK).result("Aeron Client connected");
    }

    @OpenApi(
            path = "archive/client/record",
            methods = HttpMethod.POST,
            summary = "Start recording channel",
            queryParams = {
                    @OpenApiParam(name = "channel", required = true, description = "Channel to record", example = "aeron:udp?endpoint=localhost:40000"),
                    @OpenApiParam(name = "streamId", required = true, description = "StreamId to record", example = "10")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void record(Context ctx) {
        String channel = ctx.queryParamAsClass("channel", String.class)
                .check(s -> !s.isBlank(), "channel is required").get();
        Integer streamId = ctx.queryParamAsClass("streamId", Integer.class)
                .check(Objects::nonNull, "streamId is required").get();
        long subscriptionId = aeronClient.startRecording(channel, streamId);
        ctx.status(HttpStatus.OK).result("Recording started on subscriptionId " + subscriptionId);
    }

    @OpenApi(
            path = "archive/client/replay",
            methods = HttpMethod.POST,
            summary = "Replay a recording",
            queryParams = {
                    @OpenApiParam(name = "recordingId", required = true, description = "recordingId for the recording to replay"),
                    @OpenApiParam(name = "channel", required = true, description = "Channel to replay to", example = "aeron:udp?endpoint=localhost:5000"),
                    @OpenApiParam(name = "streamId", required = true, description = "StreamId to replay to", example = "10")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void replay(Context ctx) {
        Long recordingId = ctx.queryParamAsClass("recordingId", Long.class)
                .check(Objects::nonNull, "streamId is required").get();
        String channel = ctx.queryParamAsClass("channel", String.class)
                .check(s -> !s.isBlank(), "channel is required").get();
        Integer streamId = ctx.queryParamAsClass("streamId", Integer.class)
                .check(Objects::nonNull, "streamId is required").get();
        aeronClient.replay(recordingId, channel, streamId);
        ctx.status(HttpStatus.OK).result("Replay started for recordingId " + recordingId);
    }

    @OpenApi(
            path = "archive/client/poll",
            methods = HttpMethod.POST,
            summary = "Poll recording events",
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void poll(Context ctx) {
        aeronClient.poll();
        ctx.status(HttpStatus.OK).result("Polled recordings");
    }
}
