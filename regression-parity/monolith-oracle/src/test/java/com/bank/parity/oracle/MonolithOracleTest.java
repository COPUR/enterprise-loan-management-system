package com.bank.parity.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The oracle serves the monolith's own controllers with the monolith's own rules. */
class MonolithOracleTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static OracleFixture fixture;
    private static ConfigurableApplicationContext oracle;
    private static String base;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() {
        fixture = new OracleFixture();
        oracle = fixture.startOracle();
        base = OracleFixture.baseUrl(oracle);
    }

    @AfterAll
    static void stop() {
        oracle.close();
        fixture.close();
    }

    private HttpResponse<String> call(String method, String path, String actor, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
        fixture.issuer.tokenFor(actor, Map.of(), "monolith").ifPresent(t -> b.header("Authorization", "Bearer " + t));
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void createsALoanWithTheMonolithsAmortisationFormula() throws Exception {
        HttpResponse<String> res = call("POST", "/api/v1/loans", "banker",
                "{\"customerId\":\"CUST-12345678\",\"principalAmount\":10000,\"annualInterestRate\":6.5,\"termInMonths\":24}");

        assertThat(res.statusCode()).isEqualTo(201);
        JsonNode loan = MAPPER.readTree(res.body());
        assertThat(loan.get("loanId").asText()).matches("LOAN-[0-9A-F]{8}");
        assertThat(loan.get("status").asText()).isEqualTo("CREATED");
        assertThat(loan.get("monthlyPayment").decimalValue()).isEqualByComparingTo("445.46");
        assertThat(loan.get("outstandingBalance").decimalValue()).isEqualByComparingTo("10000");
    }

    @Test
    void enforcesTheControllersRoleChecks() throws Exception {
        assertThat(call("POST", "/api/v1/customers", "customer",
                "{\"firstName\":\"Al\",\"lastName\":\"Sa\",\"email\":\"x@example.com\",\"initialCreditLimit\":5000}")
                .statusCode()).isEqualTo(403);
        assertThat(call("GET", "/api/v1/loans/LOAN-00000000", "anonymous", null).statusCode()).isEqualTo(401);
    }

    @Test
    void servesThePlainControllersNotTheEnhancedOnes() throws Exception {
        // the enhanced controller would accept PUT /approve; the plain one only knows POST
        HttpResponse<String> res = call("PUT", "/api/v1/loans/LOAN-00000000/approve", "banker", null);

        assertThat(res.statusCode()).isEqualTo(405);
    }

    @Test
    void riskAndComplianceRunOnTheirInMemoryRepositories() throws Exception {
        HttpResponse<String> risk = call("POST", "/api/v1/risk/assess", "svc_payment",
                "{\"transactionId\":\"TX-ORACLE-1\",\"amount\":60000,\"currency\":\"AED\",\"highRiskCountry\":true,\"velocityScore\":70}");
        HttpResponse<String> screen = call("POST", "/api/v1/compliance/screen", "svc_payment",
                "{\"transactionId\":\"TX-ORACLE-1\",\"customerId\":\"CUST-12345678\",\"amount\":500,\"kycVerified\":true}");

        assertThat(risk.statusCode()).isEqualTo(201);
        assertThat(MAPPER.readTree(risk.body()).get("score").asInt()).isEqualTo(100);
        assertThat(MAPPER.readTree(risk.body()).get("decision").asText()).isEqualTo("BLOCK");
        assertThat(screen.statusCode()).isEqualTo(201);
        assertThat(MAPPER.readTree(screen.body()).get("decision").asText()).isEqualTo("PASS");
    }

    @Test
    void holdsTheLargeAccountPaymentsSeedsAndKeepsTheMonolithsOwnAccounts() throws Exception {
        // ACC-44444444 (150000) is lending's seed in svc-pay-initiation-settlement; the monolith's mock has no such
        // account, so the oracle adds it next to the monolith's own four, which stay as they were
        HttpResponse<String> large = call("POST", "/api/v1/payments", "customer",
                "{\"customerId\":\"CUST-12345678\",\"fromAccountId\":\"ACC-44444444\",\"toAccountId\":\"ACC-22222222\","
                        + "\"amount\":45000.37,\"currency\":\"USD\",\"paymentType\":\"TRANSFER\"}");
        HttpResponse<String> overBalance = call("POST", "/api/v1/payments", "customer",
                "{\"customerId\":\"CUST-12345678\",\"fromAccountId\":\"ACC-11111111\",\"toAccountId\":\"ACC-22222222\","
                        + "\"amount\":30000.37,\"currency\":\"USD\",\"paymentType\":\"TRANSFER\"}");

        assertThat(large.statusCode()).as(large.body()).isEqualTo(201);
        assertThat(overBalance.statusCode()).isEqualTo(500);
    }
}
