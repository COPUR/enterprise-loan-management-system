package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_CORPORATE;
import static org.assertj.core.api.Assertions.assertThat;

/** corporatetreasury: CorporateTreasuryController over the seeded treasury consents (svc-of-business-financial-data). */
class CorporateTreasuryOracleTest {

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
    void returnsUnmaskedBalancesForAFullEntitlement() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/corporate/accounts/ACC-M-001/balances",
                TPP_CORPORATE, "DPoP", Map.of("X-Consent-ID", "CONS-TRSY-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("X-OF-Entitlement")).hasValue("FULL");
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(body.at("/Data/Balance/0/Amount/Amount").asText()).isEqualTo("15000.00");
    }

    @Test
    void listsTheCorporateAccountsIncludingVirtualOnes() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/corporate/accounts?includeVirtual=true",
                TPP_CORPORATE, "Bearer", Map.of("X-Consent-ID", "CONS-TRSY-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(res).at("/Meta/TotalRecords").asInt()).isEqualTo(3);
    }

    @Test
    void forbidsAnExpiredConsentWithTheTreasuryErrorHandler() {
        // The consent capability's global advice would turn this into a 500 if it were not scoped (see the app class).
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/corporate/accounts",
                TPP_CORPORATE, "DPoP", Map.of("X-Consent-ID", "CONS-TRSY-EXPIRED"), null);

        assertThat(res.statusCode()).isEqualTo(403);
        assertThat(OpenFinanceOracleFixture.json(res).get("code").asText()).isEqualTo("FORBIDDEN");
    }
}
