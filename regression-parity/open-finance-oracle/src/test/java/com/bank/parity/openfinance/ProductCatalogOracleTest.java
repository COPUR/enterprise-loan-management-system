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

/** productcatalog: ProductDataController over the 5 seeded products (svc-of-open-products-catalog). */
class ProductCatalogOracleTest {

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
    void listsAllFiveSeededProducts() {
        HttpResponse<String> res = fixture.call("GET", "/open-finance/v1/products",
                Map.of("X-FAPI-Interaction-ID", "ix-prd-1"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(ids(body)).containsExactly("PRD-PCA-001", "PRD-PCA-002", "PRD-RET-001", "PRD-SME-001", "PRD-SME-002");
        assertThat(body.at("/Meta/TotalRecords").asInt()).isEqualTo(5);
    }

    @Test
    void filtersByTypeCaseInsensitively() {
        HttpResponse<String> res = fixture.call("GET", "/open-finance/v1/products?type=pca",
                Map.of("X-FAPI-Interaction-ID", "ix-prd-2"), null);

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode body = OpenFinanceOracleFixture.json(res);
        assertThat(ids(body)).containsExactly("PRD-PCA-001", "PRD-PCA-002");
        assertThat(body.at("/Data/Product/0/MonthlyFee").asText()).isEqualTo("5.00");
        assertThat(body.at("/Links/Self").asText()).isEqualTo("/open-finance/v1/products?type=pca");
    }

    @Test
    void answersNotModifiedForAMatchingEtag() {
        HttpResponse<String> first = fixture.call("GET", "/open-finance/v1/products?segment=SME",
                Map.of("X-FAPI-Interaction-ID", "ix-prd-3"), null);
        String etag = first.headers().firstValue("ETag").orElseThrow();

        HttpResponse<String> second = fixture.call("GET", "/open-finance/v1/products?segment=SME",
                Map.of("X-FAPI-Interaction-ID", "ix-prd-4", "If-None-Match", etag), null);

        assertThat(second.statusCode()).isEqualTo(304);
    }

    private static List<String> ids(JsonNode body) {
        List<String> ids = new ArrayList<>();
        body.at("/Data/Product").forEach(p -> ids.add(p.get("ProductId").asText()));
        return ids;
    }
}
