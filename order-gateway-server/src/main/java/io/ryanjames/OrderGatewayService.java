package io.ryanjames;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.openapi.*;
import io.javalin.openapi.plugin.OpenApiPlugin;
import io.javalin.openapi.plugin.redoc.ReDocPlugin;
import io.javalin.openapi.plugin.swagger.SwaggerPlugin;
import io.ryanjames.aeron.AeronSubscriberService;
import io.ryanjames.aeron.MediaDriverRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

public class OrderGatewayService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderGatewayService.class);
    private static final int SERVICE_PORT = 7002;

    private static AeronSubscriberService aeronSubscriberService;
    private static MediaDriverRunner mediaDriverRunner;

    public static void main(String[] args) {
        aeronSubscriberService = new AeronSubscriberService();

        Javalin app = Javalin.create(config -> {
            config.registerPlugin(new OpenApiPlugin(pluginConfig -> {
                pluginConfig.withDefinitionConfiguration((version, definition) -> {
                    definition.withInfo(info -> info.setTitle("Order Gateway Server"));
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

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (aeronSubscriberService != null) {
                try {
                    aeronSubscriberService.close();
                } catch (Exception e) {
                    LOGGER.warn("Error stopping Aeron subscriber service on shutdown", e);
                }
            }

            if (mediaDriverRunner != null) {
                try {
                    mediaDriverRunner.close();
                } catch (Exception e) {
                    LOGGER.warn("Error stopping MediaDriver on shutdown", e);
                }
            }
        }));

        // Automatically start the aeron MediaDriver
        try {
            startMediaDriver();
            connectAeron();
        } catch (Exception e) {
            LOGGER.error("Failed to start gateway components", e);
            System.exit(1);
        }

        app.post("/gateway/addSubscriber", OrderGatewayService::addSubscriber);
        app.post("/gateway/removeSubscriber", OrderGatewayService::removeSubscriber);

        app.start(SERVICE_PORT);

        LOGGER.info("Redoc docs served at http://localhost:{}/redoc", SERVICE_PORT);
        LOGGER.info("Swagger UI served at http://localhost:{}/swagger", SERVICE_PORT);
    }

    private static void startMediaDriver() {
        mediaDriverRunner = new MediaDriverRunner();
        mediaDriverRunner.startMediaDriver();
    }

    private static void connectAeron() {
        aeronSubscriberService.connect(mediaDriverRunner.getMediaDriverDir());
    }

    @OpenApi(
            path = "/gateway/addSubscriber",
            methods = HttpMethod.POST,
            summary = "Add an aeron subscriber",
            queryParams = {
                    @OpenApiParam(name = "channel", required = true, description = "Aeron subscription channel", example = "aeron:udp?endpoint=localhost:40000"),
                    @OpenApiParam(name = "streamId", required = true, description = "Aeron subscription streamId", example = "10")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void addSubscriber(Context ctx) {
        String channel = ctx.queryParamAsClass("channel", String.class)
                .check(s -> !s.isBlank(), "channel is required").get();
        int streamId = ctx.queryParamAsClass("streamId", Integer.class)
                .check(i -> i != null && i > 0, "streamId should be a positive integer").get();

        long registrationId = aeronSubscriberService.addSubscriber(channel, streamId);

        ctx.status(HttpStatus.OK).result(
                String.format("Subscriber '%d' created with channel %s and streamId %d",
                        registrationId, channel, streamId));
    }

    @OpenApi(
            path = "/gateway/removeSubscriber",
            methods = HttpMethod.POST,
            summary = "Remove a subscriber",
            queryParams = {
                    @OpenApiParam(name = "registrationId", required = true, description = "Subscriber registration ID")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void removeSubscriber(Context ctx) {
        long registrationId = ctx.queryParamAsClass("registrationId", Long.class)
                .check(Objects::nonNull, "registrationId should not be null").get();
        aeronSubscriberService.removeSubscriber(registrationId);
        ctx.status(HttpStatus.OK).result("Subscriber removed with registration ID " + registrationId);
    }
}
