package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the production profile keeps metrics off the public API port. The management port comes from
 * {@code application-production.yml} through {@code OPENFINANCE_CA_MANAGEMENT_PORT} (0 picks a free port here);
 * the test never sets {@code management.server.port} itself. The kubelet probes stay on the server port as
 * {@code /livez} and {@code /readyz}, and readiness includes the PostgreSQL datasource.
 */
@Tag("postgres")
@Testcontainers
@ActiveProfiles("production")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "OPENFINANCE_CA_MANAGEMENT_PORT=0",
                "openfinance.internal.security.jwt-hmac-secret=${random.value}${random.value}",
                "openfinance.internal.security.internal-username=actuator-internal-client",
                "openfinance.internal.security.internal-password=${random.uuid}",
                "openfinance.tenancy.tenant-id=TEST-LFI",
                "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.test.invalid",
                "spring.security.oauth2.resourceserver.jwt.audiences=consent-api-test",
                "openfinance.security.resource-server.required-scope=consents",
                "openfinance.security.resource-server.first-party-client-ids=consent-portal-test",
                "openfinance.security.resource-server.authorize-required-acr=urn:test:acr:sca"
        })
class ActuatorExposurePostgresIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:15-alpine")
                    .withDatabaseName("consent_authorization")
                    .withUsername("consent_service")
                    .withPassword("consent_service_password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    @Test
    void productionProfileServesActuatorOnSeparateManagementPort() {
        assertThat(managementPort).isPositive().isNotEqualTo(serverPort);
    }

    @Test
    void serverPortDeniesPrometheusScrape() throws Exception {
        assertThat(get(serverPort, "/actuator/prometheus").statusCode()).isEqualTo(401);
        assertThat(get(serverPort, "/actuator/health").statusCode()).isEqualTo(401);
    }

    @Test
    void serverPortServesLivenessAndReadinessProbes() throws Exception {
        HttpResponse<String> liveness = get(serverPort, "/livez");
        HttpResponse<String> readiness = get(serverPort, "/readyz");

        assertThat(liveness.statusCode()).isEqualTo(200);
        assertThat(liveness.body()).contains("\"UP\"");
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("\"UP\"").doesNotContain("components");
    }

    @Test
    void managementPortServesPrometheusScrape() throws Exception {
        HttpResponse<String> scrape = get(managementPort, "/actuator/prometheus");

        assertThat(scrape.statusCode()).isEqualTo(200);
        assertThat(scrape.body()).contains("jvm_memory_used_bytes");
    }

    @Test
    void managementPortExposesOnlyHealthWithoutDetailsAndPrometheus() throws Exception {
        HttpResponse<String> health = get(managementPort, "/actuator/health");

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"UP\"").doesNotContain("components", "details");
        assertThat(get(managementPort, "/actuator/metrics").statusCode()).isEqualTo(401);
        assertThat(get(managementPort, "/actuator/info").statusCode()).isEqualTo(401);
        assertThat(get(managementPort, "/actuator/env").statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
