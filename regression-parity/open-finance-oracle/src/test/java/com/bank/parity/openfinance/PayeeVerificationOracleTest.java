package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_CLIENT;
import static org.assertj.core.api.Assertions.assertThat;

/** payeeverification: ConfirmationOfPayeeController over the seeded payee directory (svc-of-payee-verification). */
class PayeeVerificationOracleTest {

    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    private static String request(String iban, String name) {
        return "{\"Data\":{\"SchemeName\":\"IBAN\",\"Identification\":\"" + iban + "\",\"Name\":\"" + name + "\"}}";
    }

    @Test
    void confirmsAnExactNameMatch() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/confirmation-of-payee/confirmation",
                TPP_CLIENT, "DPoP", Map.of(), request("GB82WEST12345698765432", "Al Tareq Trading LLC"));

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
        JsonNode data = OpenFinanceOracleFixture.json(res).get("Data");
        assertThat(data.get("AccountStatus").asText()).isEqualTo("Active");
        assertThat(data.get("NameMatched").asText()).isEqualTo("Match");
    }

    @Test
    void returnsTheHolderNameOnACloseMatch() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/confirmation-of-payee/confirmation",
                TPP_CLIENT, "Bearer", Map.of(), request("GB82WEST12345698765432", "Al Tareq Tradng LLC"));

        JsonNode data = OpenFinanceOracleFixture.json(res).get("Data");
        assertThat(data.get("NameMatched").asText()).isEqualTo("CloseMatch");
        assertThat(data.get("MatchedName").asText()).isEqualTo("Al Tareq Trading LLC");
    }

    @Test
    void rejectsAnIbanWithBadCheckDigits() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/confirmation-of-payee/confirmation",
                TPP_CLIENT, "DPoP", Map.of(), request("AE29000000123456789", "Anyone"));

        assertThat(res.statusCode()).isEqualTo(400);
    }
}
