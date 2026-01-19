package io.ryanjames;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import io.javalin.openapi.OpenApiContent;
import io.javalin.openapi.OpenApiParam;
import io.javalin.openapi.OpenApiResponse;
import io.javalin.openapi.plugin.OpenApiPlugin;
import io.javalin.openapi.plugin.redoc.ReDocPlugin;
import io.javalin.openapi.plugin.swagger.SwaggerPlugin;
import io.ryanjames.aeron.AeronArchive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ArchiveApplication {

    private static final Logger LOGGER = LoggerFactory.getLogger(ArchiveApplication.class);

    private static final int SERVICE_PORT = 7003;
    private static AeronArchive aeronArchive;

    public static void main(String[] args) {
        aeronArchive = new AeronArchive();

        Javalin app = Javalin.create(config -> {
            config.registerPlugin(new OpenApiPlugin(pluginConfig -> {
                pluginConfig.withDefinitionConfiguration((version, definition) -> {
                    definition.withInfo(info -> info.setTitle("Aeron Archive Service"));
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

        app.post("/archive/start", ArchiveApplication::startArchive);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (aeronArchive != null) {
                try {
                    aeronArchive.close();
                } catch (Exception e) {
                    LOGGER.warn("Error stopping Archive on shutdown", e);
                }
            }
        }));

        app.start(SERVICE_PORT);

        LOGGER.info("Redoc docs served at http://localhost:{}/redoc", SERVICE_PORT);
        LOGGER.info("Swagger UI served at http://localhost:{}/swagger", SERVICE_PORT);
    }

    @OpenApi(
            path = "/archive/start",
            methods = HttpMethod.POST,
            summary = "Start the Archive",
            queryParams = {
                    @OpenApiParam(name = "dir", required = true, description = "Aeron directory path", example = "../aeron"),
                    @OpenApiParam(name = "controlChannel", required = true, description = "Archive control channel", example = "aeron:udp?endpoint=0.0.0.0:4400"),
                    @OpenApiParam(name = "recordingEventsChannel", required = true, description = "Archive recording events channel", example = "aeron:udp?control-mode=dynamic|control=localhost:4401")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void startArchive(Context ctx) {
        String dir = ctx.queryParamAsClass("dir", String.class)
                .check(s -> !s.isBlank(), "dir is required").get();
        String controlChannel = ctx.queryParamAsClass("controlChannel", String.class)
                .check(s -> !s.isBlank(), "controlChannel is required").get();
        String recordingEventsChannel = ctx.queryParamAsClass("recordingEventsChannel", String.class)
                .check(s -> !s.isBlank(), "recordingEventsChannel is required").get();
        aeronArchive.startArchive(dir, controlChannel, recordingEventsChannel);
        ctx.status(HttpStatus.OK).result("Aeron Archive started");
    }
}
