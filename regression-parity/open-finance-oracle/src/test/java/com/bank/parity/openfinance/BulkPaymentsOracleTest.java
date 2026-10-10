package com.bank.parity.openfinance;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * bulkpayments: the monolith's BulkPaymentsController over its in-memory adapters (LP-09,
 * svc-pay-bulk-orchestration). The monolith authorises files with its own seeded consents (CONS-BULK-001,
 * CONS-BULK-EXPIRED, CONS-BULK-RO, all TPP-001), never with the consent capability's; one consent carries any
 * number of files. Processing advances on each status poll: Processing on the first, the final status on the
 * second; the report shows the final status at once.
 */
class BulkPaymentsOracleTest {

    private static final String TPP = "of_tpp_client";
    private static final String PATH = "/open-finance/v1/file-payments";
    private static final String GOOD_FILE = "instruction_id,payee_iban,amount\n"
            + "INS-1,AE070331234567890123456,100.00\nINS-2,AE460260001015555555555,250.50";
    private static OpenFinanceOracleFixture fixture;

    @BeforeAll
    static void start() {
        fixture = new OpenFinanceOracleFixture();
    }

    @AfterAll
    static void stop() {
        fixture.close();
    }

    static String sha256(String content) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    private static String upload(String consentId, String content) throws Exception {
        return "{\"Data\":{\"ConsentId\":\"" + consentId + "\",\"FileName\":\"payroll.csv\",\"FileContent\":"
                + OpenFinanceOracleFixture.MAPPER.writeValueAsString(content) + ",\"FileHash\":\"" + sha256(content)
                + "\",\"Currency\":\"AED\",\"IntegrityMode\":\"PartialRejection\"}}";
    }

    private static HttpResponse<String> post(String actor, Map<String, String> extra, String body) {
        Map<String, String> headers = new java.util.HashMap<>(Map.of("x-idempotency-key", "key-" + UUID.randomUUID()));
        headers.putAll(extra);
        return fixture.fapi("POST", PATH, actor, "DPoP", headers, body);
    }

    private static String uploadGoodFile() throws Exception {
        HttpResponse<String> res = post(TPP, Map.of(), upload("CONS-BULK-001", GOOD_FILE));
        assertThat(res.statusCode()).isEqualTo(202);
        return OpenFinanceOracleFixture.json(res).get("Data").get("FilePaymentId").asText();
    }

    @Test
    void acceptsAFileForProcessingAndReplaysItsKey() throws Exception {
        String key = "key-" + UUID.randomUUID();
        HttpResponse<String> first = post(TPP, Map.of("x-idempotency-key", key), upload("CONS-BULK-001", GOOD_FILE));

        assertThat(first.statusCode()).isEqualTo(202);
        JsonNode data = OpenFinanceOracleFixture.json(first).get("Data");
        assertThat(data.get("FilePaymentId").asText()).startsWith("FILE-BULK-");
        assertThat(data.get("Status").asText()).isEqualTo("Processing");
        assertThat(data.get("AcceptedCount").asInt()).isEqualTo(2);
        assertThat(first.headers().firstValue("X-OF-Idempotency")).contains("MISS");

        HttpResponse<String> replay = post(TPP, Map.of("x-idempotency-key", key), upload("CONS-BULK-001", GOOD_FILE));
        assertThat(replay.statusCode()).isEqualTo(202);
        assertThat(replay.headers().firstValue("X-OF-Idempotency")).contains("HIT");
        assertThat(OpenFinanceOracleFixture.json(replay).get("Data").get("FilePaymentId").asText())
                .isEqualTo(data.get("FilePaymentId").asText());

        HttpResponse<String> otherBody = post(TPP, Map.of("x-idempotency-key", key),
                upload("CONS-BULK-001", GOOD_FILE + "\nINS-3,AE070331234567890123456,1.00"));
        assertThat(otherBody.statusCode()).isEqualTo(409);
    }

    @Test
    void oneConsentCarriesAnyNumberOfFiles() throws Exception {
        assertThat(uploadGoodFile()).isNotEqualTo(uploadGoodFile());
    }

    @Test
    void eachPollAdvancesProcessingAndTheReportShowsTheFinalStatusAtOnce() throws Exception {
        String id = uploadGoodFile();

        HttpResponse<String> report = fixture.fapi("GET", PATH + "/" + id + "/report", TPP, "DPoP", Map.of(), null);
        assertThat(report.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(report).get("Data").get("Status").asText()).isEqualTo("Completed");
        assertThat(OpenFinanceOracleFixture.json(report).get("Data").get("Items").get(1).get("Amount").asText())
                .isEqualTo("250.50");

        HttpResponse<String> first = fixture.fapi("GET", PATH + "/" + id, TPP, "DPoP", Map.of(), null);
        assertThat(OpenFinanceOracleFixture.json(first).get("Data").get("Status").asText()).isEqualTo("Processing");
        HttpResponse<String> second = fixture.fapi("GET", PATH + "/" + id, TPP, "DPoP",
                Map.of("If-None-Match", first.headers().firstValue("ETag").orElseThrow()), null);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(OpenFinanceOracleFixture.json(second).get("Data").get("Status").asText()).isEqualTo("Completed");
        HttpResponse<String> notModified = fixture.fapi("GET", PATH + "/" + id, TPP, "DPoP",
                Map.of("If-None-Match", second.headers().firstValue("ETag").orElseThrow()), null);
        assertThat(notModified.statusCode()).isEqualTo(304);
    }

    @Test
    void refusesConsentsItDoesNotHoldOrThatAreNotUsable() throws Exception {
        assertThat(message(post(TPP, Map.of(), upload("CONS-BULK-UNKNOWN", GOOD_FILE)), 403)).isEqualTo("Consent not found");
        assertThat(message(post("of_tpp_other", Map.of("x-fapi-financial-id", "TPP-002"),
                upload("CONS-BULK-001", GOOD_FILE)), 403)).isEqualTo("Consent participant mismatch");
        assertThat(message(post(TPP, Map.of(), upload("CONS-BULK-EXPIRED", GOOD_FILE)), 403)).isEqualTo("Consent expired");
        assertThat(message(post(TPP, Map.of(), upload("CONS-BULK-RO", GOOD_FILE)), 403))
                .isEqualTo("Required scope missing: bulk-payment");
    }

    @Test
    void aRetryUnderAnExpiredConsentIsRefusedBeforeTheReplay() throws Exception {
        String key = "key-" + UUID.randomUUID();
        assertThat(post(TPP, Map.of("x-idempotency-key", key), upload("CONS-BULK-001", GOOD_FILE)).statusCode())
                .isEqualTo(202);

        HttpResponse<String> retry = post(TPP, Map.of("x-idempotency-key", key), upload("CONS-BULK-EXPIRED", GOOD_FILE));
        assertThat(message(retry, 403)).isEqualTo("Consent expired");
    }

    @Test
    void anotherTppGets403AndAnUnknownFile404() throws Exception {
        String id = uploadGoodFile();

        HttpResponse<String> other = fixture.fapi("GET", PATH + "/" + id, "of_tpp_other", "DPoP",
                Map.of("x-fapi-financial-id", "TPP-002"), null);
        assertThat(message(other, 403)).isEqualTo("Consent participant mismatch");
        assertThat(fixture.fapi("GET", PATH + "/FILE-BULK-unknown", TPP, "DPoP", Map.of(), null).statusCode())
                .isEqualTo(404);
        assertThat(fixture.fapi("GET", PATH + "/FILE-BULK-unknown/report", TPP, "DPoP", Map.of(), null).statusCode())
                .isEqualTo(404);
    }

    @Test
    void aMissingHeaderOrAnUnreadableBodyIs500() throws Exception {
        assertThat(message(post(TPP, Map.of("X-FAPI-Interaction-ID", ""), upload("CONS-BULK-001", GOOD_FILE)), 500))
                .isEqualTo("Unexpected error occurred");
        assertThat(message(post(TPP, Map.of(), "\"not a file\""), 500)).isEqualTo("Unexpected error occurred");
    }

    @Test
    void needsAToken() throws Exception {
        assertThat(post(OpenFinanceOracleFixture.ANONYMOUS, Map.of(), upload("CONS-BULK-001", GOOD_FILE)).statusCode())
                .isEqualTo(401);
    }

    private static String message(HttpResponse<String> res, int status) {
        assertThat(res.statusCode()).as(res.body()).isEqualTo(status);
        return OpenFinanceOracleFixture.json(res).get("message").asText();
    }
}
