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
import io.ryanjames.aeron.AeronClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

public class OrderEntryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderEntryService.class);

    private static final int SERVICE_PORT = 7001;
    private static AeronClient aeronClient;

    public static void main(String[] args) {
        aeronClient = new AeronClient();

        Javalin app = Javalin.create(config -> {
            config.registerPlugin(new OpenApiPlugin(pluginConfig -> {
                pluginConfig.withDefinitionConfiguration((version, definition) -> {
                    definition.withInfo(info -> info.setTitle("Order Entry Service"));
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

        app.post("/client/connect", OrderEntryService::connect);
        app.post("/client/addPublication", OrderEntryService::addPublication);
        app.post("/client/removePublication", OrderEntryService::removePublication);
        app.post("/client/publishMessage", OrderEntryService::publishMessage);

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
            path = "/client/connect",
            methods = HttpMethod.POST,
            summary = "Start the Aeron Client",
            queryParams = @OpenApiParam(name = "dir", required = true, description = "Aeron directory path", example = "../aeron"),
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void connect(Context ctx) {
        String dir = ctx.queryParamAsClass("dir", String.class)
                .check(s -> !s.isBlank(), "dir is required").get();
        aeronClient.connect(dir);
        ctx.status(HttpStatus.OK).result("Aeron Client connected");
    }

    @OpenApi(
            path = "/client/addPublication",
            methods = HttpMethod.POST,
            summary = "Add a publication",
            queryParams = {
                    @OpenApiParam(name = "channel", required = true, description = "Publication channel", example = "aeron:udp?endpoint=localhost:40000"),
                    @OpenApiParam(name = "streamId", required = true, description = "Publication streamId", example = "10")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void addPublication(Context ctx) {
        String channel = ctx.queryParamAsClass("channel", String.class)
                .check(s -> !s.isBlank(), "channel is required").get();
        int streamId = ctx.queryParamAsClass("streamId", Integer.class)
                .check(i -> i != null && i > 0, "streamId should be a positive integer").get();

        long registrationId = aeronClient.addPublication(channel, streamId);
        ctx.status(HttpStatus.OK).result(
                String.format("Publication '%d' created with channel %s and streamId %d",
                        registrationId, channel, streamId));
    }

    @OpenApi(
            path = "/client/removePublication",
            methods = HttpMethod.POST,
            summary = "Remove a publication",
            queryParams = {
                    @OpenApiParam(name = "registrationId", required = true, description = "Publication registration ID")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void removePublication(Context ctx) {
        long registrationId = ctx.queryParamAsClass("registrationId", Long.class)
                .check(Objects::nonNull, "registrationId should not be null").get();
        aeronClient.removePublication(registrationId);
        ctx.status(HttpStatus.OK).result("Publication removed with registration ID " + registrationId);
    }

    @OpenApi(
            path = "/client/publishMessage",
            methods = HttpMethod.POST,
            summary = "Publish a message",
            queryParams = {
                    @OpenApiParam(name = "registrationId", required = true, description = "Publication registration ID"),
                    @OpenApiParam(name = "message", required = true, description = "Message to send")
            },
            responses = @OpenApiResponse(status = "200", content = @OpenApiContent(from = String.class))
    )
    private static void publishMessage(Context ctx) {
        Long registrationId = ctx.queryParamAsClass("registrationId", Long.class)
                .check(Objects::nonNull, "registrationId should not be null").get();
        String message = ctx.queryParamAsClass("message", String.class)
                .check(Objects::nonNull, "message is required").get();
        aeronClient.sendMessage(registrationId, message);
        ctx.status(HttpStatus.OK).result("Message published to " + registrationId);
    }
}
