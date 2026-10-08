package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * requesttopay: the monolith's PayRequestController over its in-memory repository and status cache (LP-10,
 * svc-pay-request-to-pay). The TPP is whatever x-fapi-financial-id says; Authorization and DPoP are only checked
 * for being present and non-blank.
 */
class RequestToPayOracleTest {

    private static final String TPP = "rtp_tpp";
    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    private static String payRequest(String amount, String currency) {
        return "{\"Data\":{\"PsuId\":\"PSU-001\",\"CreditorName\":\"Al Tareq Trading LLC\","
                + "\"InstructedAmount\":{\"Amount\":\"" + amount + "\",\"Currency\":\"" + currency + "\"}}}";
    }

    private static String create() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/par", TPP, "DPoP", Map.of(),
                payRequest("500.00", "AED"));
        assertThat(res.statusCode()).isEqualTo(201);
        return OpenFinanceOracleFixture.json(res).get("Data").get("ConsentId").asText();
    }

    @Test
    void createsAPayRequestAwaitingAuthorisation() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/par", TPP, "DPoP", Map.of(),
                payRequest("500.00", "AED"));

        assertThat(res.statusCode()).isEqualTo(201);
        JsonNode body = OpenFinanceOracleFixture.json(res);
        String id = body.get("Data").get("ConsentId").asText();
        assertThat(id).startsWith("CONS-RTP-");
        assertThat(body.get("Data").get("Status").asText()).isEqualTo("AwaitingAuthorisation");
        assertThat(body.get("Links").get("Self").asText()).isEqualTo("/open-finance/v1/payment-consents/" + id);
        assertThat(res.headers().firstValue("Location").orElseThrow()).endsWith("/open-finance/v1/payment-consents/" + id);
    }

    @Test
    void rejectsAnAmountThatIsNotANumber() {
        HttpResponse<String> res = fixture.fapi("POST", "/open-finance/v1/par", TPP, "DPoP", Map.of(),
                payRequest("abc", "AED"));

        assertThat(res.statusCode()).isEqualTo(400);
    }

    @Test
    void acceptsThenRefusesASecondDecision() {
        String id = create();

        HttpResponse<String> accept = fixture.fapi("POST", "/open-finance/v1/payment-consents/" + id + "/accept", TPP,
                "DPoP", Map.of(), "{\"paymentId\":\"PAY-1\"}");
        assertThat(accept.statusCode()).isEqualTo(201);
        assertThat(OpenFinanceOracleFixture.json(accept).get("Data").get("PaymentId").asText()).isEqualTo("PAY-1");

        HttpResponse<String> reject = fixture.fapi("POST", "/open-finance/v1/payment-consents/" + id + "/reject", TPP,
                "DPoP", Map.of(), "{}");
        assertThat(reject.statusCode()).isEqualTo(400);
        assertThat(OpenFinanceOracleFixture.json(reject).get("code").asText()).isEqualTo("REQUEST_FINALIZED");
    }

    @Test
    void anotherTppGets400AndAnUnknownIdGets404() {
        String id = create();

        HttpResponse<String> other = fixture.fapi("GET", "/open-finance/v1/payment-consents/" + id, "rtp_tpp_other",
                "DPoP", Map.of("x-fapi-financial-id", "TPP-002"), null);
        assertThat(other.statusCode()).isEqualTo(400);

        HttpResponse<String> unknown = fixture.fapi("GET", "/open-finance/v1/payment-consents/CONS-RTP-unknown", TPP,
                "DPoP", Map.of(), null);
        assertThat(unknown.statusCode()).isEqualTo(404);
    }
}
