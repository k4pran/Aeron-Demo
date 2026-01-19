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
import io.ryanjames.aeron.MediaDriverRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MediaDriverService {
    private static final Logger LOGGER = LoggerFactory.getLogger(MediaDriverService.class);

    private static final int SERVICE_PORT = 7000;
    private static MediaDriverRunner mediaDriverRunner;

    public static void main(String[] args) {
        mediaDriverRunner = new MediaDriverRunner();

        Javalin app = Javalin.create(config -> {
            config.registerPlugin(new OpenApiPlugin(pluginConfig ->
                    pluginConfig.withDefinitionConfiguration((version, definition) ->
                            definition.withInfo(info -> info.setTitle("Aeron MediaDriver")))));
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

        app.post("/mediadriver/start", MediaDriverService::startDriver);
        app.post("/mediadriver/stop",  MediaDriverService::stopDriver);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (mediaDriverRunner != null && mediaDriverRunner.isRunning()) {
                try {
                    mediaDriverRunner.stop();
                } catch (Exception e) {
                    LOGGER.warn("Error stopping MediaDriver on shutdown", e);
                }
            }
        }));

        app.start(SERVICE_PORT);

        LOGGER.info("Redoc docs served at http://localhost:{}/redoc", SERVICE_PORT);
        LOGGER.info("Swagger UI served at http://localhost:{}/swagger", SERVICE_PORT);
    }

    @OpenApi(
            path = "/mediadriver/start",
            methods = HttpMethod.POST,
            summary = "Start the Aeron MediaDriver",
            queryParams = {
                    @OpenApiParam(name = "mediaDriverDir", required = true, description = "Aeron Media Driver directory path", example = "../aeron")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void startDriver(Context ctx) {
        String dir = ctx.queryParamAsClass("mediaDriverDir", String.class)
                .check(s -> !s.isBlank(), "mediaDriverDir is required").get();
        mediaDriverRunner.start(dir);
        ctx.status(HttpStatus.OK).result("MediaDriver started");
    }

    @OpenApi(
            path = "/mediadriver/stop",
            methods = HttpMethod.POST,
            summary = "Stop the Aeron MediaDriver",
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void stopDriver(Context ctx) {
        mediaDriverRunner.stop();
        ctx.status(HttpStatus.OK).result("MediaDriver stopped");
    }
}
