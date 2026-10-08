package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_CLIENT;
import static org.assertj.core.api.Assertions.assertThat;

/** consent: ConsentManagementController over InMemoryConsentStore (svc-of-consent-authorization). */
class ConsentOracleTest {

    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    private static String create(String customerId) {
        return "{\"customerId\":\"" + customerId + "\",\"participantId\":\"TPP-001\","
                + "\"scopes\":[\"ReadAccounts\",\"read_balances\"],\"purpose\":\"Budgeting\","
                + "\"expiresAt\":\"" + Instant.now().plus(30, ChronoUnit.DAYS) + "\"}";
    }

    @Test
    void createsAuthorizesAndReadsAConsent() {
        HttpResponse<String> created = fixture.fapi("POST", "/open-finance/v1/consents", TPP_CLIENT, "DPoP",
                Map.of(), create("PSU-001"));

        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode consent = OpenFinanceOracleFixture.json(created);
        String id = consent.get("consentId").asText();
        assertThat(id).startsWith("CONSENT-");
        assertThat(created.headers().firstValue("Location")).hasValue("/open-finance/v1/consents/" + id);
        assertThat(consent.get("status").asText()).isEqualTo("PENDING");
        // the monolith returns the scope set in no fixed order
        assertThat(consent.get("scopes")).extracting(JsonNode::asText).containsExactlyInAnyOrder("READACCOUNTS", "READBALANCES");

        HttpResponse<String> authorized = fixture.fapi("POST", "/open-finance/v1/consents/" + id + "/authorize",
                TPP_CLIENT, "DPoP", Map.of(), null);
        assertThat(authorized.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(authorized).get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(OpenFinanceOracleFixture.json(authorized).get("active").asBoolean()).isTrue();

        HttpResponse<String> read = fixture.fapi("GET", "/open-finance/v1/consents/" + id, TPP_CLIENT, "DPoP",
                Map.of(), null);
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(read).get("customerId").asText()).isEqualTo("PSU-001");
    }

    @Test
    void requiresTheDpopAuthorizationScheme() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/consents", TPP_CLIENT, "Bearer",
                Map.of(), create("PSU-002"));

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(OpenFinanceOracleFixture.json(res).get("message").asText())
                .isEqualTo("Authorization header must use DPoP token type");
    }

    @Test
    void answersNotFoundForAnUnknownConsent() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/consents/CONSENT-NOPE", TPP_CLIENT, "DPoP",
                Map.of(), null);

        assertThat(res.statusCode()).isEqualTo(404);
    }
}
