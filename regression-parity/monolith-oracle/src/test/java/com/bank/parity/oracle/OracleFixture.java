package com.bank.parity.oracle;

import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.auth.LocalJwtIssuer;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;

/** One local issuer plus oracle instances on random ports, each with its own in-memory state. */
final class OracleFixture implements AutoCloseable {

    static final Path CATALOG = Path.of("../catalog");

    final LocalJwtIssuer issuer;

    OracleFixture() {
        issuer = LocalJwtIssuer.start(ActorRegistry.load(CATALOG.resolve("actors.yaml")));
    }

    ConfigurableApplicationContext startOracle() {
        return new SpringApplicationBuilder(MonolithOracleApplication.class)
                .run("--server.port=0",
                        "--oracle.oidc.issuer-uri=" + issuer.issuerUri(),
                        "--oracle.oidc.jwk-set-uri=" + issuer.jwksUri(),
                        "--spring.main.banner-mode=off");
    }

    static String baseUrl(ConfigurableApplicationContext ctx) {
        int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return "http://127.0.0.1:" + port;
    }

    @Override
    public void close() {
        issuer.close();
    }
}
