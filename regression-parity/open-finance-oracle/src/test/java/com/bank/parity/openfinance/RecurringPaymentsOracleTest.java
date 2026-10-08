package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * recurringpayments: the monolith's RecurringPaymentController (VRP mandates and collections) over its in-memory
 * adapters (LP-08, svc-pay-recurring-mandates). The TPP is whatever x-fapi-financial-id says; any PsuId gets an
 * AUTHORISED mandate; Authorization and DPoP are only checked for being present and non-blank.
 */
class RecurringPaymentsOracleTest {

    private static final String TPP = "of_tpp_client";
    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    private static String mandate(String amount, String currency) {
        return "{\"Data\":{\"PsuId\":\"PSU-001\",\"Limit\":{\"Amount\":\"" + amount + "\",\"Currency\":\"" + currency
                + "\"},\"ExpiryDateTime\":\"2099-01-01T00:00:00Z\"}}";
    }

    private static String collection(String mandateId, String amount) {
        return "{\"Data\":{\"ConsentId\":\"" + mandateId + "\",\"InstructedAmount\":{\"Amount\":\"" + amount
                + "\",\"Currency\":\"AED\"}}}";
    }

    private static String create() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/vrp/payment-consents", TPP, "DPoP", Map.of(),
                mandate("500", "AED"));
        assertThat(res.statusCode()).isEqualTo(201);
        return OpenFinanceOracleFixture.json(res).get("Data").get("ConsentId").asText();
    }

    @Test
    void createsAnAuthorisedMandateForAnyPsu() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/vrp/payment-consents", TPP, "DPoP", Map.of(),
                mandate("500", "aed"));

        assertThat(res.statusCode()).isEqualTo(201);
        JsonNode data = OpenFinanceOracleFixture.json(res).get("Data");
        assertThat(data.get("ConsentId").asText()).startsWith("CONS-VRP-");
        assertThat(data.get("Status").asText()).isEqualTo("Authorised");
        assertThat(data.get("Limit").get("Amount").asText()).isEqualTo("500.00");
        assertThat(data.get("Limit").get("Currency").asText()).isEqualTo("aed");
    }

    @Test
    void readsTheMandateWithTheCacheHeader() {
        String id = create();

        HttpResponse<String> res = fixture.fapi("GET", "/open-finance/v1/vrp/payment-consents/" + id, TPP, "DPoP",
                Map.of(), null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("X-OF-Cache")).contains("MISS");
        assertThat(res.headers().firstValue("ETag")).isPresent();
    }

    @Test
    void collectsAndReadsThePayment() {
        String id = create();

        HttpResponse<String> collect = fixture.fapi("POST", "/open-finance/v1/vrp/payments", TPP, "DPoP",
                Map.of("x-idempotency-key", "oracle-test-collect"), collection(id, "25"));
        assertThat(collect.statusCode()).isEqualTo(201);
        String paymentId = OpenFinanceOracleFixture.json(collect).get("Data").get("PaymentId").asText();
        assertThat(paymentId).startsWith("PAY-VRP-");

        HttpResponse<String> read = fixture.fapi("GET", "/open-finance/v1/vrp/payments/" + paymentId, TPP, "DPoP",
                Map.of(), null);
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(read).get("Data").get("InstructedAmount").get("Amount").asText())
                .isEqualTo("25.00");
    }

    @Test
    void anUnknownMandateIs404AndAnotherTppsIs403() {
        String id = create();

        HttpResponse<String> unknown = fixture.fapi("GET", "/open-finance/v1/vrp/payment-consents/CONS-VRP-unknown",
                TPP, "DPoP", Map.of(), null);
        assertThat(unknown.statusCode()).isEqualTo(404);

        HttpResponse<String> other = fixture.fapi("GET", "/open-finance/v1/vrp/payment-consents/" + id, "of_tpp_other",
                "DPoP", Map.of("x-fapi-financial-id", "TPP-002"), null);
        assertThat(other.statusCode()).isEqualTo(403);
        assertThat(OpenFinanceOracleFixture.json(other).get("message").asText()).isEqualTo("Consent participant mismatch");
    }
}
