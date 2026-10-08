package com.bank.parity.openfinance;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import static com.bank.parity.openfinance.OpenFinanceOracleFixture.ANONYMOUS;
import static com.bank.parity.openfinance.OpenFinanceOracleFixture.TPP_PSU;
import static org.assertj.core.api.Assertions.assertThat;

/** The oracle's local stand-in for the FAPI resource-server layer the monolith's controllers assume. */
class OpenFinanceOracleSecurityTest {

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
    void protectedEndpointsNeedAToken() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/accounts", ANONYMOUS, "DPoP",
                Map.of("X-Consent-ID", "CONS-AIS-001"), null);

        assertThat(res.statusCode()).isEqualTo(401);
    }

    @Test
    void protectedEndpointsRejectATokenTheIssuerDidNotSign() {
        Map<String, String> headers = new HashMap<>(OpenFinanceOracleFixture.fapiHeaders());
        headers.put("X-Consent-ID", "CONS-AIS-001");
        headers.put("Authorization", "DPoP eyJhbGciOiJub25lIn0.eyJzdWIiOiJQU1UtMDAxIn0.");

        assertThat(fixture.call("GET", "/open-finance/v1/accounts", headers, null).statusCode()).isEqualTo(401);
    }

    @Test
    void theTppStillComesFromTheFapiFinancialIdHeaderAsInTheMonolith() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/accounts", TPP_PSU, "DPoP",
                Map.of("X-Consent-ID", "CONS-AIS-001", "x-fapi-financial-id", "TPP-OTHER"), null);

        assertThat(res.statusCode()).isEqualTo(403);
    }

    @Test
    void publicEndpointsDoNotValidateTheTokenButTheControllerChecksTheScheme() {
        Map<String, String> bearer = Map.of("X-FAPI-Interaction-ID", "ix-pub-1", "Authorization", "Bearer not-a-jwt");
        Map<String, String> basic = Map.of("X-FAPI-Interaction-ID", "ix-pub-2", "Authorization", "Basic dXNlcjpwdw==");

        assertThat(fixture.call("GET", "/open-finance/v1/atms", bearer, null).statusCode()).isEqualTo(200);
        assertThat(fixture.call("GET", "/open-finance/v1/products", basic, null).statusCode()).isEqualTo(400);
    }

    @Test
    void unknownPathsAreNotFoundRatherThanTheConsentHandlersCatchAll() {
        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/no-such-resource", TPP_PSU, "Bearer",
                Map.of(), null);

        assertThat(res.statusCode()).isEqualTo(404);
    }

    @Test
    void healthIsOpen() {
        assertThat(fixture.call("GET", "/actuator/health", Map.of(), null).statusCode()).isEqualTo(200);
    }
}
