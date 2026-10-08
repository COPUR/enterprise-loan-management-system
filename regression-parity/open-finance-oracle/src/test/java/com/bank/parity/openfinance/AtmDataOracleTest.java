package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** atmdata: the monolith's AtmDataController over its InMemoryAtmDirectoryAdapter seed (svc-of-atm-directory). */
class AtmDataOracleTest {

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
    void listsTheSeededAtmsWithoutAToken() {
        HttpResponse<String> res = fixture.call("GET", "/open-finance/v1/atms",
                Map.of("X-FAPI-Interaction-ID", "ix-atm-1"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("X-FAPI-Interaction-ID")).hasValue("ix-atm-1");
        assertThat(res.headers().firstValue("Cache-Control").orElseThrow()).contains("max-age=60").contains("public");
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(ids(body)).containsExactly("ATM-001", "ATM-002", "ATM-003");
        assertThat(body.at("/Meta/TotalRecords").asInt()).isEqualTo(3);
        assertThat(body.at("/Links/Self").asText()).isEqualTo("/open-finance/v1/atms");
        assertThat(body.at("/Data/ATM/2/Status").asText()).isNotBlank();
    }

    @Test
    void radiusSearchUsesTheMonolithsDistanceFilter() {
        HttpResponse<String> res = fixture.call("GET", "/open-finance/v1/atms?lat=25.2048&long=55.2708&radius=1",
                Map.of("X-FAPI-Interaction-ID", "ix-atm-2"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(ids(OpenFinanceOracleFixture.json(res))).containsExactly("ATM-001");
    }

    @Test
    void rejectsARadiusAboveFiftyKilometres() {
        HttpResponse<String> res = fixture.call("GET", "/open-finance/v1/atms?lat=25.2&long=55.2&radius=51",
                Map.of("X-FAPI-Interaction-ID", "ix-atm-3"), null);

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(OpenFinanceOracleFixture.json(res).get("code").asText()).isEqualTo("INVALID_REQUEST");
    }

    private static List<String> ids(JsonNode body) {
        List<String> ids = new ArrayList<>();
        body.at("/Data/ATM").forEach(atm -> ids.add(atm.get("AtmId").asText()));
        return ids;
    }
}
