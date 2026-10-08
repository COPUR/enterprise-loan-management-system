package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_PSU;
import static org.assertj.core.api.Assertions.assertThat;

/** accountinformation: AccountInformationController over the seeded AIS consents and accounts (svc-of-personal-financial-data). */
class AccountInformationOracleTest {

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
    void listsTheAccountsTheConsentCoversForTheConsentedTpp() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/accounts", TPP_PSU, "DPoP",
                Map.of("X-Consent-ID", "CONS-AIS-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("X-OF-Cache")).hasValue("MISS");
        JsonNode body = OpenFinanceOracleFixture.json(res);
        List<String> ids = new ArrayList<>();
        body.at("/Data/Account").forEach(a -> ids.add(a.get("AccountId").asText()));
        assertThat(ids).containsExactly("ACC-001", "ACC-002");
        assertThat(body.at("/Data/Account/0/IBAN").asText()).contains("*");
        assertThat(body.at("/Meta/TotalRecords").asInt()).isEqualTo(2);
    }

    @Test
    void returnsBalancesWithTheMonolithsAmounts() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/accounts/ACC-001/balances", TPP_PSU, "Bearer",
                Map.of("X-Consent-ID", "CONS-AIS-001"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(body.at("/Data/Balance/0/Amount/Amount").asText()).isEqualTo("1200.50");
        assertThat(body.at("/Data/Balance/0/Amount/Currency").asText()).isEqualTo("AED");
    }

    @Test
    void forbidsAnAccountOutsideTheConsent() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/accounts/ACC-003", TPP_PSU, "DPoP",
                Map.of("X-Consent-ID", "CONS-AIS-001"), null);

        assertThat(res.statusCode()).isEqualTo(403);
        assertThat(OpenFinanceOracleFixture.json(res).get("code").asText()).isEqualTo("FORBIDDEN");
    }
}
