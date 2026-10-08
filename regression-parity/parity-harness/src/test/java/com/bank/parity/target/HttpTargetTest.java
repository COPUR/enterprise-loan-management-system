package com.bank.parity.target;

import com.bank.parity.auth.TokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HttpTargetTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastAudience = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastPath.set(exchange.getRequestURI().getPath());
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = exchange.getRequestURI().getPath().equals("/plain")
                    ? "boom".getBytes(StandardCharsets.UTF_8)
                    : "{\"id\":\"T-1\",\"displayName\":\"widget\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type",
                    exchange.getRequestURI().getPath().equals("/plain") ? "text/plain" : "application/json");
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/plain") ? 500 : 201, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private TokenProvider tokens() {
        return (actor, vars, audience) -> {
            lastAudience.set(audience);
            return actor.equals("anonymous") ? Optional.empty() : Optional.of("tok-" + actor);
        };
    }

    private HttpTarget target(Map<String, String> baseUrls) {
        RouteTable routes = RouteTable.load(Path.of("src/test/resources/catalog-fixture/routes/services.yaml"));
        return new HttpTarget("services", routes, baseUrls, tokens());
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void sendsTransformedRequestWithBearerTokenScopedToTheService() throws Exception {
        HttpTarget target = target(Map.of("svc-demo", base()));
        JsonNode body = mapper.readTree("{\"name\":\"widget\"}");

        Exchange ex = target.execute("demo.create", "banker", Map.of(), body,
                Map.of("currency", mapper.readTree("\"USD\"")));

        assertThat(ex.runnable()).isTrue();
        assertThat(ex.status()).isEqualTo(201);
        assertThat(ex.body()).isEqualTo(mapper.readTree("{\"id\":\"T-1\",\"name\":\"widget\"}"));
        assertThat(lastAuth.get()).isEqualTo("Bearer tok-banker");
        assertThat(lastAudience.get()).isEqualTo("svc-demo");
        assertThat(mapper.readTree(lastBody.get()))
                .isEqualTo(mapper.readTree("{\"displayName\":\"widget\",\"currency\":\"USD\"}"));
    }

    @Test
    void rendersPathParamsFromVariables() {
        HttpTarget target = target(Map.of("svc-demo", base()));

        target.execute("demo.get", "anonymous", Map.of("thingId", "${thingId}"), null,
                Map.of("thingId", mapper.getNodeFactory().textNode("T-9")));

        assertThat(lastPath.get()).isEqualTo("/things/T-9");
        assertThat(lastAuth.get()).isNull();
    }

    @Test
    void unknownOperationIsNotRunnable() {
        Exchange ex = target(Map.of("svc-demo", base())).execute("demo.delete", "banker", Map.of(), null, Map.of());

        assertThat(ex.runnable()).isFalse();
        assertThat(ex.notRunnableReason()).contains("no route");
    }

    @Test
    void serviceWithoutBaseUrlIsNotRunnable() {
        Exchange ex = target(Map.of()).execute("demo.get", "banker", Map.of("thingId", "x"), null, Map.of());

        assertThat(ex.runnable()).isFalse();
        assertThat(ex.notRunnableReason()).contains("svc-demo");
    }

    @Test
    void nonJsonBodiesAreKeptAsText() {
        RouteTable routes = RouteTable.of("services", Map.of("demo.plain", Route.simple("svc-demo", "GET", "/plain")));
        HttpTarget target = new HttpTarget("services", routes, Map.of("svc-demo", base()), tokens());

        Exchange ex = target.execute("demo.plain", "banker", Map.of(), null, Map.of());

        assertThat(ex.status()).isEqualTo(500);
        assertThat(ex.body().asText()).isEqualTo("boom");
    }

    @Test
    void connectionFailureIsReportedAsTransportError() {
        HttpTarget target = target(Map.of("svc-demo", "http://127.0.0.1:1"));

        Exchange ex = target.execute("demo.get", "banker", Map.of("thingId", "x"), null, Map.of());

        assertThat(ex.runnable()).isTrue();
        assertThat(ex.transportError()).isNotNull();
    }
}
