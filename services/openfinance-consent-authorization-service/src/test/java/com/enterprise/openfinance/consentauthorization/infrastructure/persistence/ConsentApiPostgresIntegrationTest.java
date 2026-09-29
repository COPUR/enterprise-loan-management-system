package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The consent API over real HTTP with the production profile: the real security filter chain and Spring Boot's
 * issuer-uri JwtDecoder (against an in-JVM issuer), the event-context filter, JPA and the transactional outbox on
 * PostgreSQL. Assertions combine the HTTP outcome with the committed {@code consents} and {@code event_outbox}
 * rows.
 */
@Tag("postgres")
@Testcontainers
@ActiveProfiles("production")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "OPENFINANCE_CA_MANAGEMENT_PORT=0",
                "openfinance.internal.security.jwt-hmac-secret=${random.value}${random.value}",
                "openfinance.internal.security.internal-username=api-internal-client",
                "openfinance.internal.security.internal-password=${random.uuid}",
                "openfinance.tenancy.tenant-id=TEST-LFI",
                "spring.security.oauth2.resourceserver.jwt.audiences=" + FapiTestTokens.AUDIENCE,
                "openfinance.security.resource-server.required-scope=" + FapiTestTokens.REQUIRED_SCOPE,
                "openfinance.security.resource-server.first-party-client-ids=" + FapiTestTokens.FIRST_PARTY_CLIENT,
                "openfinance.security.resource-server.authorize-required-acr=" + FapiTestTokens.SCA_ACR
        })
class ConsentApiPostgresIntegrationTest {

    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();
    private static final String CONSENTS_PATH = "/open-finance/v1/consents";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:15-alpine")
                    .withDatabaseName("consent_authorization")
                    .withUsername("consent_service")
                    .withPassword("consent_service_password");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private final FapiTestTokens tokens = new FapiTestTokens(ISSUER);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE TABLE consent_authorization.event_outbox, "
                + "consent_authorization.authorization_code_grants, "
                + "consent_authorization.consent_scopes, "
                + "consent_authorization.consents CASCADE");
    }

    /**
     * UAE-C32: every consent operation over real HTTP with signed DPoP-bound tokens, the real filter chains and the
     * real JPA and outbox wiring. Each command commits its consent row with exactly one outbox row that carries the
     * request's interaction id and the configured tenant; reads write nothing.
     */
    @Test
    void fullLifecycleWithRealSecurityAndOutbox() throws Exception {
        String customerId = "CUST-PG-LIFECYCLE-" + UUID.randomUUID();
        String tppToken = tokens.accessToken().sign();
        String psuToken = tokens.psuAccessToken(customerId).sign();

        String createId = UUID.randomUUID().toString();
        HttpResponse<String> created = send("POST", CONSENTS_PATH, tppToken, createId, consentBody(customerId));
        assertThat(created.statusCode()).isEqualTo(201);
        String consentId = objectMapper.readTree(created.body()).path("consentId").asString();
        String consentPath = CONSENTS_PATH + "/" + consentId;
        assertThat(created.headers().firstValue("Location")).contains(consentPath);

        HttpResponse<String> read = send("GET", consentPath, tppToken, UUID.randomUUID().toString(), null);
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(read.body()).path("status").asString()).isEqualTo("PENDING");

        String authorizeId = UUID.randomUUID().toString();
        HttpResponse<String> authorized = send("POST", consentPath + "/authorize", psuToken, authorizeId, null);
        assertThat(authorized.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(authorized.body()).path("status").asString()).isEqualTo("AUTHORIZED");

        HttpResponse<String> listed = send("GET", CONSENTS_PATH, psuToken, UUID.randomUUID().toString(), null);
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(listed.body()).path(0).path("consentId").asString()).isEqualTo(consentId);

        HttpResponse<String> foreign = send("GET", consentPath,
                tokens.accessToken().authorizedParty("TPP-PG-OTHER").sign(), UUID.randomUUID().toString(), null);
        assertThat(foreign.statusCode()).as("another participant cannot see the consent").isEqualTo(404);

        String revokeId = UUID.randomUUID().toString();
        HttpResponse<String> revoked = send("PATCH", consentPath + "/revoke", psuToken, revokeId,
                "{\"reason\":\"Customer ended sharing\"}");
        assertThat(revoked.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(revoked.body()).path("status").asString()).isEqualTo("REVOKED");

        Map<String, Object> consent = jdbc.queryForMap(
                "select customer_id, participant_id, status, revocation_reason, authorized_at, revoked_at "
                        + "from consent_authorization.consents where consent_id = ?",
                consentId);
        assertThat(consent)
                .containsEntry("customer_id", customerId)
                .containsEntry("participant_id", FapiTestTokens.TPP_CLIENT)
                .containsEntry("status", "REVOKED")
                .containsEntry("revocation_reason", "Customer ended sharing");
        assertThat(consent.get("authorized_at")).isNotNull();
        assertThat(consent.get("revoked_at")).isNotNull();

        List<Map<String, Object>> outbox = jdbc.queryForList(
                "select event_type, correlation_id, tenant_id, aggregate_id "
                        + "from consent_authorization.event_outbox order by occurred_at, created_at");
        assertThat(outbox)
                .as("one fact per command; the reads, the list and the refused read wrote nothing")
                .extracting(row -> row.get("event_type"), row -> row.get("correlation_id"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ConsentCreated", createId),
                        org.assertj.core.groups.Tuple.tuple("ConsentAuthorized", authorizeId),
                        org.assertj.core.groups.Tuple.tuple("ConsentRevoked", revokeId));
        assertThat(outbox).allSatisfy(row -> assertThat(row)
                .containsEntry("tenant_id", "TEST-LFI")
                .containsEntry("aggregate_id", consentId));
    }

    @Test
    void outboxCarriesRequestInteractionIdAndTenant() throws Exception {
        String interactionId = UUID.randomUUID().toString();
        String causationId = UUID.randomUUID().toString();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-FAPI-Interaction-ID", interactionId);
        headers.put("X-Causation-ID", causationId);
        headers.put("traceparent", TRACEPARENT);

        HttpResponse<String> response = createConsent(headers);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.headers().firstValue("X-FAPI-Interaction-ID")).contains(interactionId);
        String consentId = objectMapper.readTree(response.body()).path("consentId").asString();
        Map<String, Object> outbox = jdbc.queryForMap(
                "select correlation_id, tenant_id, causation_id, traceparent, event_type "
                        + "from consent_authorization.event_outbox where aggregate_id = ?",
                consentId);
        assertThat(outbox)
                .containsEntry("correlation_id", interactionId)
                .containsEntry("tenant_id", "TEST-LFI")
                .containsEntry("causation_id", causationId)
                .containsEntry("traceparent", TRACEPARENT)
                .containsEntry("event_type", "ConsentCreated");
    }

    @Test
    void dropsEmailShapedCausationAndInvalidTraceparent() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        headers.put("X-Causation-ID", "customer@example.com");
        headers.put("traceparent", "not-a-traceparent");

        HttpResponse<String> response = createConsent(headers);

        assertThat(response.statusCode()).isEqualTo(201);
        Map<String, Object> outbox = jdbc.queryForMap(
                "select causation_id, traceparent from consent_authorization.event_outbox");
        assertThat(outbox.get("causation_id")).isNull();
        assertThat(outbox.get("traceparent")).isNull();
    }

    @Test
    void mismatchedTenantIsRejectedWith403BeforeAnyWrite() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        headers.put("X-Tenant-ID", "OTHER-LFI");

        HttpResponse<String> response = createConsent(headers);

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(objectMapper.readTree(response.body()).path("message").asString())
                .isEqualTo("Tenant context mismatch");
        assertThat(count("consents")).isZero();
        assertThat(count("event_outbox")).isZero();
    }

    @Test
    void malformedInteractionIdIsRejectedWith400BeforeAnyWrite() throws Exception {
        HttpResponse<String> response = createConsent(Map.of("X-FAPI-Interaction-ID", "interaction-1"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(objectMapper.readTree(response.body()).path("code").asString()).isEqualTo("INVALID_REQUEST");
        assertThat(response.headers().firstValue("X-FAPI-Interaction-ID"))
                .hasValueSatisfying(generated -> assertThat(UUID.fromString(generated)).isNotNull());
        assertThat(count("consents")).isZero();
        assertThat(count("event_outbox")).isZero();
    }

    /**
     * A DPoP-bound request over real HTTP; the proof's htu is the absolute request URL without its query.
     */
    private HttpResponse<String> send(String method, String path, String accessToken, String interactionId,
                                      String body) throws IOException, InterruptedException {
        String url = "http://localhost:" + port + path;
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Authorization", "DPoP " + accessToken)
                .header("DPoP", tokens.proof(method, url, accessToken).sign())
                .header("X-FAPI-Interaction-ID", interactionId)
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String consentBody(String customerId) {
        return """
                {
                  "customerId": "%s",
                  "participantId": "%s",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "PostgreSQL API lifecycle test",
                  "expiresAt": "%s"
                }
                """.formatted(customerId, FapiTestTokens.TPP_CLIENT, Instant.now().plus(2, ChronoUnit.DAYS));
    }

    private HttpResponse<String> createConsent(Map<String, String> contextHeaders)
            throws IOException, InterruptedException {
        String url = "http://localhost:" + port + CONSENTS_PATH;
        String accessToken = tokens.accessToken().sign();
        String body = """
                {
                  "customerId": "CUST-PG-API-1",
                  "participantId": "%s",
                  "scopes": ["ReadAccounts", "ReadBalances"],
                  "purpose": "PostgreSQL API integration test",
                  "expiresAt": "%s"
                }
                """.formatted(FapiTestTokens.TPP_CLIENT, Instant.now().plus(2, ChronoUnit.DAYS));
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "DPoP " + accessToken)
                .header("DPoP", tokens.proof("POST", url, accessToken).sign())
                .POST(HttpRequest.BodyPublishers.ofString(body));
        contextHeaders.forEach(request::header);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private long count(String table) {
        Long count = jdbc.queryForObject("select count(*) from consent_authorization." + table, Long.class);
        return count == null ? 0 : count;
    }
}
