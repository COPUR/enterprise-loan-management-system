package com.bank.parity.oracle;

import com.bank.shared.kernel.domain.DomainEvent;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The oracle's event recorder ({@code ORACLE_PARITY_ENDPOINTS=true}): what the monolith publishes in-process
 * (customer events, basis {@code published}) and what its aggregates register without anyone publishing
 * (loan and payment events, basis {@code registered}), served at {@code /__oracle/events} for the parity
 * harness. Every event appears exactly once, in order, with {@code seq} from 1.
 */
class OracleEventRecorderTest {

    /** Reads money with its scale: BigDecimal floats, and no stripping of 100.00 to 1E+2 in the tree. */
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .configure(com.fasterxml.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false);
    private static OracleFixture fixture;
    private static ConfigurableApplicationContext oracle;
    private static String base;
    /** Every domain event the monolith's ApplicationEventPublisher carried: what the sagas would see. */
    private static final List<DomainEvent> PUBLISHED = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void start() {
        fixture = new OracleFixture();
        oracle = fixture.startOracle("--oracle.parity-endpoints.enabled=true");
        oracle.addApplicationListener((ApplicationListener<ApplicationEvent>) e -> {
            if (e instanceof PayloadApplicationEvent<?> p && p.getPayload() instanceof DomainEvent d) {
                PUBLISHED.add(d);
            }
        });
        base = OracleFixture.baseUrl(oracle);
    }

    @AfterAll
    static void stop() {
        oracle.close();
        fixture.close();
    }

    private static JsonNode json(HttpResponse<String> res) throws Exception {
        return MAPPER.readTree(res.body());
    }

    private static long watermark() throws Exception {
        HttpResponse<String> res = fixture.call(base, "GET", "/__oracle/events/watermark", "anonymous", null);
        assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
        JsonNode body = json(res);
        assertThat(body.get("recorder").asText()).isEqualTo("on");
        return body.get("watermark").asLong();
    }

    private static JsonNode eventsSince(long since) throws Exception {
        HttpResponse<String> res = fixture.call(base, "GET", "/__oracle/events?since=" + since, "anonymous", null);
        assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
        return json(res);
    }

    private static List<JsonNode> eventsOf(JsonNode window, String aggregateId) {
        List<JsonNode> out = new java.util.ArrayList<>();
        window.get("events").forEach(e -> {
            if (aggregateId.equals(e.get("aggregateId").asText())) {
                out.add(e);
            }
        });
        return out;
    }

    @Test
    void customerCreateThenReserveIsPublishedLikeTheMonolithsJpaRepositoryDoes() throws Exception {
        long before = watermark();

        HttpResponse<String> created = fixture.call(base, "POST", "/api/v1/customers", "banker",
                "{\"firstName\":\"Ali\",\"lastName\":\"Sample\",\"email\":\"recorder-cu@example.com\","
                        + "\"initialCreditLimit\":10000,\"currency\":\"USD\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String customerId = json(created).get("customerId").asText();
        HttpResponse<String> reserved = fixture.call(base, "POST", "/api/v1/customers/" + customerId + "/credit/reserve",
                "banker", "{\"amount\":100,\"currency\":\"USD\"}");
        assertThat(reserved.statusCode()).as(reserved.body()).isEqualTo(200);

        JsonNode window = eventsSince(before);
        List<JsonNode> events = eventsOf(window, customerId);
        assertThat(events).extracting(e -> e.get("type").asText())
                .containsExactly("CustomerCreatedEvent", "CustomerCreditReservedEvent");
        assertThat(events).extracting(e -> e.get("basis").asText()).containsOnly("published");
        assertThat(events).extracting(e -> e.get("aggregateType").asText()).containsOnly("Customer");
        assertThat(events).extracting(e -> e.get("seq").asLong()).isSorted().allMatch(seq -> seq > before);
        JsonNode reserve = events.get(1).get("payload");
        assertThat(reserve.get("customerId").get("value").asText()).isEqualTo(customerId);
        assertThat(reserve.get("reservedAmount").get("amount").decimalValue()).isEqualTo(new java.math.BigDecimal("100.00"));
        assertThat(reserve.get("reservedAmount").get("currency").asText()).isEqualTo("USD");
        assertThat(reserve.has("eventId")).as("volatile eventId is not part of the wire payload").isFalse();
        assertThat(reserve.has("occurredOn")).as("volatile occurredOn is not part of the wire payload").isFalse();

        // the monolith's JpaCustomerRepository publishes after save, then clears: the sagas' bus saw both
        assertThat(PUBLISHED).extracting(DomainEvent::getEventType).contains("CustomerCreatedEvent", "CustomerCreditReservedEvent");

        long after = window.get("watermark").asLong();
        assertThat(after).isEqualTo(watermark());
        JsonNode empty = eventsSince(after);
        assertThat(empty.get("events")).isEmpty();
        assertThat(empty.get("watermark").asLong()).isEqualTo(after);
    }

    @Test
    void loanLifecycleIsRecordedOnceAsRegisteredAndNeverPublished() throws Exception {
        long before = watermark();
        int publishedBefore = PUBLISHED.size();

        HttpResponse<String> created = fixture.call(base, "POST", "/api/v1/loans", "banker",
                "{\"customerId\":\"CUST-12345678\",\"principalAmount\":10000,\"annualInterestRate\":6.5,\"termInMonths\":24,\"currency\":\"USD\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String loanId = json(created).get("loanId").asText();
        for (String action : List.of("approve", "disburse")) {
            HttpResponse<String> res = fixture.call(base, "POST", "/api/v1/loans/" + loanId + "/" + action, "banker", null);
            assertThat(res.statusCode()).as(action + ": " + res.body()).isEqualTo(200);
        }
        HttpResponse<String> payoff = fixture.call(base, "POST", "/api/v1/loans/" + loanId + "/payments", "customer",
                "{\"amount\":10000.00,\"currency\":\"USD\"}");
        assertThat(payoff.statusCode()).as(payoff.body()).isEqualTo(200);
        assertThat(json(payoff).get("status").asText()).isEqualTo("FULLY_PAID");
        // a read saves nothing and must add no event
        assertThat(fixture.call(base, "GET", "/api/v1/loans/" + loanId, "banker", null).statusCode()).isEqualTo(200);

        List<JsonNode> events = eventsOf(eventsSince(before), loanId);
        assertThat(events).extracting(e -> e.get("type").asText()).containsExactly(
                "LoanCreatedEvent", "LoanApprovedEvent", "LoanDisbursedEvent", "LoanPaymentMadeEvent", "LoanFullyPaidEvent");
        assertThat(events).extracting(e -> e.get("basis").asText()).containsOnly("registered");
        assertThat(events).extracting(e -> e.get("aggregateType").asText()).containsOnly("Loan");
        JsonNode disbursed = events.get(2).get("payload");
        assertThat(disbursed.get("loanId").get("value").asText()).isEqualTo(loanId);
        assertThat(disbursed.get("customerId").get("value").asText()).isEqualTo("CUST-12345678");
        assertThat(disbursed.get("principalAmount").get("amount").decimalValue()).isEqualTo(new java.math.BigDecimal("10000.00"));
        assertThat(disbursed.get("disbursementDate").asText()).matches("\\d{4}-\\d{2}-\\d{2}");
        JsonNode paid = events.get(3).get("payload");
        assertThat(paid.get("previousBalance").get("amount").decimalValue()).isEqualTo(new java.math.BigDecimal("10000.00"));
        assertThat(paid.get("newBalance").get("amount").decimalValue()).isEqualTo(new java.math.BigDecimal("0.00"));

        // F7: the monolith never publishes loan events; recording them must not start publishing them
        assertThat(PUBLISHED.subList(publishedBefore, PUBLISHED.size()))
                .filteredOn(e -> e.getClass().getPackageName().startsWith("com.bank.loan"))
                .as("published loan events").isEmpty();
    }

    @Test
    void paymentFlowIsRecordedOnceThroughTheRepositoryProxy() throws Exception {
        long before = watermark();

        // PM-01: create and read back, then confirm (a second save of the same aggregate)
        HttpResponse<String> created = fixture.call(base, "POST", "/api/v1/payments", "customer",
                "{\"customerId\":\"CUST-12345678\",\"fromAccountId\":\"ACC-11111111\",\"toAccountId\":\"ACC-22222222\","
                        + "\"amount\":1500.00,\"currency\":\"USD\",\"paymentType\":\"TRANSFER\",\"description\":\"rent\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String paymentId = json(created).get("paymentId").asText();
        assertThat(fixture.call(base, "GET", "/api/v1/payments/" + paymentId, "customer", null).statusCode()).isEqualTo(200);
        HttpResponse<String> confirmed = fixture.call(base, "POST", "/api/v1/payments/" + paymentId + "/confirm", "banker", null);
        assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);

        List<JsonNode> events = eventsOf(eventsSince(before), paymentId);
        assertThat(events).extracting(e -> e.get("type").asText()).containsExactly("PaymentCreatedEvent", "PaymentCompletedEvent");
        assertThat(events).extracting(e -> e.get("basis").asText()).containsOnly("registered");
        assertThat(events).extracting(e -> e.get("aggregateType").asText()).containsOnly("Payment");
        JsonNode completed = events.get(1).get("payload");
        assertThat(completed.get("paymentId").get("value").asText()).isEqualTo(paymentId);
        assertThat(completed.get("amount").get("amount").decimalValue()).isEqualTo(new java.math.BigDecimal("1500.00"));
    }
}
