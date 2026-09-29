package com.enterprise.openfinance.consentauthorization.infrastructure.functional;

import com.enterprise.openfinance.consentauthorization.Application;
import com.enterprise.openfinance.consentauthorization.support.FapiTestTokens;
import com.enterprise.openfinance.consentauthorization.support.TestIssuerServer;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

/**
 * User journeys over real HTTP and the real security filter chains: the TPP creates consents, the PSU approves
 * and revokes them in the bank's first-party channel with SCA, and the TPP completes the embedded
 * authorization-code flow (enabled here as under an ADR-015 exception).
 */
@Tag("functional")
@Tag("e2e")
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "openfinance.consent.persistence.mode=inmemory",
                "openfinance.outbox.enabled=false",
                "openfinance.internal.tokens.storage=memory",
                "openfinance.internal.secrets.storage=memory",
                "openfinance.security.oauth2.embedded-authorization-server-enabled=true",
                "openfinance.security.oauth2.clients[0].client-id=uat-mobile-client",
                "openfinance.security.oauth2.clients[0].participant-id=TPP-UAT-PKCE",
                "openfinance.security.oauth2.clients[0].redirect-uris[0]=https://tpp.example/callback"
        }
)
@ActiveProfiles("test")
@Import(ConsentManagementUatTest.ClockConfiguration.class)
class ConsentManagementUatTest {

    private static final Instant INITIAL_TIME = Instant.parse("2026-02-09T10:00:00Z");
    private static final TestIssuerServer ISSUER = TestIssuerServer.shared();

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", ISSUER::issuer);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MutableClock mutableClock;

    private final FapiTestTokens tokens = new FapiTestTokens(ISSUER);

    @BeforeEach
    void setUp() {
        mutableClock.setInstant(INITIAL_TIME);
        RestAssured.baseURI = "http://localhost";
        RestAssured.port = port;
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    @Test
    void shouldCompleteConsentLifecycleForUserJourney() {
        String psuToken = tokens.psuAccessToken("CUST-UAT-1001").sign();
        Response created = asTpp("TPP-UAT-01", "POST", "/open-finance/v1/consents")
                .body("""
                        {
                          "customerId": "CUST-UAT-1001",
                          "participantId": "TPP-UAT-01",
                          "scopes": ["ReadAccounts", "ReadBalances"],
                          "purpose": "Budgeting with TPP",
                          "expiresAt": "%s"
                        }
                        """.formatted(mutableClock.instant().plus(3, ChronoUnit.DAYS)))
                .when()
                .post("/open-finance/v1/consents")
                .then()
                .statusCode(201)
                .body("consentId", notNullValue())
                .body("status", equalTo("PENDING"))
                .extract()
                .response();

        String consentId = created.jsonPath().getString("consentId");

        dpopRequest(psuToken, "POST", "/open-finance/v1/consents/" + consentId + "/authorize")
                .when()
                .post("/open-finance/v1/consents/{consentId}/authorize", consentId)
                .then()
                .statusCode(200)
                .body("status", equalTo("AUTHORIZED"))
                .body("active", equalTo(true));

        dpopRequest(psuToken, "PATCH", "/open-finance/v1/consents/" + consentId + "/revoke")
                .body("""
                        {"reason":"Customer ended sharing"}
                        """)
                .when()
                .patch("/open-finance/v1/consents/{consentId}/revoke", consentId)
                .then()
                .statusCode(200)
                .body("status", equalTo("REVOKED"))
                .body("revocationReason", equalTo("Customer ended sharing"))
                .body("active", equalTo(false));

        dpopRequest(psuToken, "GET", "/open-finance/v1/consents/" + consentId)
                .when()
                .get("/open-finance/v1/consents/{consentId}", consentId)
                .then()
                .statusCode(200)
                .body("status", equalTo("REVOKED"))
                .body("active", equalTo(false));
    }

    @Test
    void shouldRejectInvalidPermissionAsBadRequest() {
        asTpp("TPP-UAT-02", "POST", "/open-finance/v1/consents")
                .body("""
                        {
                          "customerId": "CUST-UAT-1002",
                          "participantId": "TPP-UAT-02",
                          "scopes": ["ReadAdminData"],
                          "purpose": "Invalid permission validation",
                          "expiresAt": "%s"
                        }
                        """.formatted(mutableClock.instant().plus(1, ChronoUnit.DAYS)))
                .when()
                .post("/open-finance/v1/consents")
                .then()
                .statusCode(400)
                .body("code", equalTo("INVALID_REQUEST"))
                .body("message", containsString("invalid scope"));
    }

    @Test
    /**
     * Over HTTP the GET derives the status at read time ({@code statusAt(now)}), so this journey proves what the
     * PSU and TPP see, not what is stored; persisting EXPIRED is proven on PostgreSQL by
     * {@code ConsentDurabilityPostgresIntegrationTest#authorizePastExpiryPersistsExpiredAndOneFactDespiteTheRejection}.
     */
    void shouldReturnConflictForExpiredConsentAuthorizationAndReportExpiredStatus() {
        String psuToken = tokens.psuAccessToken("CUST-UAT-1003").sign();
        Response created = asTpp("TPP-UAT-03", "POST", "/open-finance/v1/consents")
                .body("""
                        {
                          "customerId": "CUST-UAT-1003",
                          "participantId": "TPP-UAT-03",
                          "scopes": ["ReadAccounts"],
                          "purpose": "Short lived consent",
                          "expiresAt": "%s"
                        }
                        """.formatted(mutableClock.instant().plus(30, ChronoUnit.SECONDS)))
                .when()
                .post("/open-finance/v1/consents")
                .then()
                .statusCode(201)
                .extract()
                .response();

        String consentId = created.jsonPath().getString("consentId");
        mutableClock.setInstant(mutableClock.instant().plus(31, ChronoUnit.SECONDS));

        dpopRequest(psuToken, "POST", "/open-finance/v1/consents/" + consentId + "/authorize")
                .when()
                .post("/open-finance/v1/consents/{consentId}/authorize", consentId)
                .then()
                .statusCode(409)
                .body("code", equalTo("CONFLICT"))
                .body("message", containsString("expired"));

        dpopRequest(psuToken, "GET", "/open-finance/v1/consents/" + consentId)
                .when()
                .get("/open-finance/v1/consents/{consentId}", consentId)
                .then()
                .statusCode(200)
                .body("status", equalTo("EXPIRED"))
                .body("active", equalTo(false));
    }

    @Test
    void shouldCompletePkceAuthorizationCodeJourney() throws Exception {
        Response created = asTpp("TPP-UAT-PKCE", "POST", "/open-finance/v1/consents")
                .body("""
                        {
                          "customerId": "CUST-UAT-PKCE",
                          "participantId": "TPP-UAT-PKCE",
                          "scopes": ["ReadAccounts", "ReadBalances"],
                          "purpose": "PKCE authorization flow",
                          "expiresAt": "%s"
                        }
                        """.formatted(mutableClock.instant().plus(2, ChronoUnit.DAYS)))
                .when()
                .post("/open-finance/v1/consents")
                .then()
                .statusCode(201)
                .extract()
                .response();

        String consentId = created.jsonPath().getString("consentId");

        dpopRequest(tokens.psuAccessToken("CUST-UAT-PKCE").sign(),
                "POST", "/open-finance/v1/consents/" + consentId + "/authorize")
                .when()
                .post("/open-finance/v1/consents/{consentId}/authorize", consentId)
                .then()
                .statusCode(200);

        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))
        );

        Response authorizeResponse = given()
                .accept("*/*")
                .redirects().follow(false)
                .queryParam("response_type", "code")
                .queryParam("client_id", "uat-mobile-client")
                .queryParam("redirect_uri", "https://tpp.example/callback")
                .queryParam("scope", "ReadAccounts ReadBalances")
                .queryParam("state", "uat-state")
                .queryParam("consent_id", consentId)
                .queryParam("code_challenge", challenge)
                .queryParam("code_challenge_method", "S256")
                .when()
                .get("/oauth2/authorize")
                .then()
                .statusCode(302)
                .extract()
                .response();

        String location = authorizeResponse.getHeader("Location");
        String code = location.substring(location.indexOf("code=") + 5, location.indexOf("&state="));

        given()
                .contentType("application/x-www-form-urlencoded")
                .accept("application/json")
                .formParam("grant_type", "authorization_code")
                .formParam("code", code)
                .formParam("code_verifier", verifier)
                .formParam("client_id", "uat-mobile-client")
                .formParam("redirect_uri", "https://tpp.example/callback")
                .when()
                .post("/oauth2/token")
                .then()
                .statusCode(200)
                .body("access_token", notNullValue())
                .body("refresh_token", notNullValue())
                .body("token_type", equalTo("Bearer"));
    }

    private RequestSpecification asTpp(String participantId, String method, String path) {
        return dpopRequest(tokens.accessToken().authorizedParty(participantId).sign(), method, path);
    }

    /**
     * A DPoP-bound request; the proof's htu is the absolute request URL of this server without its query.
     */
    private RequestSpecification dpopRequest(String accessToken, String method, String path) {
        return given()
                .contentType("application/json")
                .accept("application/json")
                .header("Authorization", "DPoP " + accessToken)
                .header("DPoP", tokens.proof(method, "http://localhost:" + port + path, accessToken).sign())
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(INITIAL_TIME);
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }

        void setInstant(Instant next) {
            current.set(next);
        }
    }
}
