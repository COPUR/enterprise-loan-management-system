package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_PSU;
import static org.assertj.core.api.Assertions.assertThat;

/** bankingmetadata: MetadataController over the seeded metadata consents and parties (svc-of-banking-metadata). */
class BankingMetadataOracleTest {

    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    @Test
    void returnsThePartiesOfAConsentedAccount() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/metadata/accounts/ACC-001/parties", TPP_PSU,
                "DPoP", Map.of("X-Consent-ID", "CONS-META-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(body.at("/Data/Party/0/FullLegalName").asText()).isEqualTo("Al Tareq Trading LLC");
        assertThat(body.at("/Data/Party/0/KYCStatus").asText()).isEqualTo("VERIFIED");
    }

    @Test
    void listsStandingOrdersOfTheConsentedAccounts() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/metadata/standing-orders", TPP_PSU,
                "DPoP", Map.of("X-Consent-ID", "CONS-META-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(res).at("/Meta/TotalRecords").asInt()).isEqualTo(3);
    }

    @Test
    void forbidsAnExpiredConsent() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/metadata/accounts/ACC-001", TPP_PSU,
                "DPoP", Map.of("X-Consent-ID", "CONS-META-EXPIRED"), null);

        assertThat(res.statusCode()).isEqualTo(403);
    }
}
