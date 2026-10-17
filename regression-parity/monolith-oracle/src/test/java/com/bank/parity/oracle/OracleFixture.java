package com.bank.parity.oracle;

import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.auth.LocalJwtIssuer;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One local issuer plus oracle instances on random ports, each with its own in-memory state. */
final class OracleFixture implements AutoCloseable {

    static final Path CATALOG = Path.of("../catalog");

    final LocalJwtIssuer issuer;
    private final HttpClient http = HttpClient.newHttpClient();

    OracleFixture() {
        issuer = LocalJwtIssuer.start(ActorRegistry.load(CATALOG.resolve("actors.yaml")));
    }

    /** Boots an oracle as the image would run it: the parity endpoints stay off unless {@code extraArgs} turn them on. */
    ConfigurableApplicationContext startOracle(String... extraArgs) {
        List<String> args = new ArrayList<>(List.of("--server.port=0",
                "--oracle.oidc.issuer-uri=" + issuer.issuerUri(),
                "--oracle.oidc.jwk-set-uri=" + issuer.jwksUri(),
                "--spring.main.banner-mode=off"));
        args.addAll(List.of(extraArgs));
        return new SpringApplicationBuilder(MonolithOracleApplication.class).run(args.toArray(String[]::new));
    }

    static String baseUrl(ConfigurableApplicationContext ctx) {
        int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return "http://127.0.0.1:" + port;
    }

    /** One HTTP call as {@code actor} (the catalog's actors.yaml; "anonymous" sends no token). */
    HttpResponse<String> call(String base, String method, String path, String actor, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
        issuer.tokenFor(actor, Map.of(), "monolith").ifPresent(t -> b.header("Authorization", "Bearer " + t));
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Override
    public void close() {
        issuer.close();
    }
}
