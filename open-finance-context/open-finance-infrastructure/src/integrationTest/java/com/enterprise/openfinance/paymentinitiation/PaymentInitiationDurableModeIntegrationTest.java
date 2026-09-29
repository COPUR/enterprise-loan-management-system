package com.enterprise.openfinance.paymentinitiation;

import com.enterprise.openfinance.paymentinitiation.domain.command.SubmitPaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsent;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentInitiationUseCase;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentConsentPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.TransactionalOutboxPaymentEventAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.DltAuditOutcome;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.JdbcDltAuditTrail;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventContextFilter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentTransactionAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JpaPaymentTransactionAdapter;
import com.enterprise.openfinance.paymentinitiation.support.RequireDockerInCi;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PostgreSQL proof, through the deployable provider and its use case, that each durable
 * persistence mode commits the aggregate, the outbox fact and the idempotency binding in one
 * transaction (HLD § 3.1, § 8 and § 23.2). The two modes differ only in the payment adapter.
 */
@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
abstract class PaymentInitiationDurableModeIntegrationTest {

    private static final String TPP = "TPP-DURABLE";
    /**
     * Not one of the seeded fixture consents (DDD-05): the deployable provider still wires the seeded
     * InMemoryPaymentConsentAdapter, so these ITs bring their own consent and prove persistence, not
     * seed data.
     */
    private static final String CONSENT = "CONS-DURABLE-IT";
    private static final String DEBTOR = "ACC-DEBTOR-001";
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");
    /** Seeded with exactly 50.00 in the simulator and used only by the lost-binding scenario. */
    private static final String LOW_BALANCE_DEBTOR = "ACC-LOW-001";
    private static final BigDecimal LOW_BALANCE = new BigDecimal("50.00");
    private static final String CREDITOR_IBAN = "AE120001000000123456789";
    private static final String RESERVATION_METER = "open.finance.funds.reservation";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("openfinance")
            .withUsername("openfinance")
            .withPassword("openfinance-test");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private PaymentInitiationUseCase paymentInitiationUseCase;

    @Autowired
    private PaymentTransactionPort paymentTransactionPort;

    @Autowired
    private PaymentEventPort paymentEventPort;

    @Autowired
    private JdbcDltAuditTrail dltAuditTrail;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private FundsReservationPort fundsReservationPort;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private OpenFinanceEventContextFilter eventContextFilter;

    abstract Class<? extends PaymentTransactionPort> expectedPaymentAdapter();

    /**
     * DB-01, UAE-C05: payment_transaction.amount is NUMERIC(19,4) and authoritative (HLD 7.1). An
     * amount the column would round, or cannot hold, is rejected with 400 before anything is written.
     */
    @ParameterizedTest
    @ValueSource(strings = {"1.23456", "0.00001", "1E+16"})
    void shouldRejectAnAmountTheAuthoritativeColumnCannotHoldExactlyWith400AndPersistNothing(String amount)
            throws Exception {
        String idempotencyKey = "KEY-AMOUNT-" + UUID.randomUUID();
        int outboxBefore = count("open_finance.event_outbox");

        mockMvc().perform(apiPayment(idempotencyKey, amount))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(rows("open_finance.payment_transaction", "idempotency_key", idempotencyKey)).isZero();
        assertThat(rows("open_finance.payment_idempotency", "idempotency_key", idempotencyKey)).isZero();
        assertThat(count("open_finance.event_outbox")).isEqualTo(outboxBefore);
    }

    /**
     * DB-01, UAE-C05: the published PaymentSubmitted amount equals the authoritative NUMERIC(19,4) row
     * numerically (HLD 7.1, 17), including the 19-significant-digit maximum and the XD-02 golden value.
     */
    @ParameterizedTest
    @ValueSource(strings = {"100.10", "999999999999999.9999", "123456789012345.6789"})
    void shouldPublishExactlyTheAmountTheAuthoritativeRowHolds(String amount) throws Exception {
        String idempotencyKey = "KEY-EXACT-" + UUID.randomUUID();

        MvcResult created = mockMvc().perform(apiPayment(idempotencyKey, amount))
                .andExpect(status().isCreated())
                .andReturn();

        String paymentId = new ObjectMapper().readTree(created.getResponse().getContentAsString())
                .path("Data").path("PaymentId").asText();
        BigDecimal row = jdbc.queryForObject(
                "SELECT amount FROM open_finance.payment_transaction WHERE payment_id = ?",
                BigDecimal.class, paymentId);
        String published = jdbc.queryForObject(
                "SELECT payload ->> 'amount' FROM open_finance.event_outbox WHERE aggregate_id = ?",
                String.class, paymentId);
        assertThat(row).isEqualByComparingTo(amount);
        assertThat(new BigDecimal(published))
                .as("payload->>'amount' %s equals payment_transaction.amount %s numerically", published, row)
                .isEqualByComparingTo(row);
        assertThat(jdbc.queryForObject("""
                SELECT (e.payload ->> 'amount')::numeric = p.amount
                FROM open_finance.event_outbox e
                JOIN open_finance.payment_transaction p ON p.payment_id = e.aggregate_id
                WHERE p.payment_id = ?
                """, Boolean.class, paymentId))
                .as("PostgreSQL compares the same two values as equal")
                .isTrue();
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(eventContextFilter)
                .build();
    }

    /** Future-dated, so no funds hold is involved; only the amount varies. */
    private static MockHttpServletRequestBuilder apiPayment(String idempotencyKey, String amount) {
        String executionDate = LocalDate.now(ZoneOffset.UTC).plusDays(30).toString();
        return post("/open-finance/v1/payments")
                .header("Authorization", "DPoP durable-mode-token")
                .header("DPoP", "proof-jwt")
                .header("X-FAPI-Interaction-ID", UUID.randomUUID().toString())
                .header("x-fapi-financial-id", TPP)
                .header("X-Idempotency-Key", idempotencyKey)
                .header("x-jws-signature", "detached-signature")
                .contentType("application/json")
                .accept("application/json")
                .content("""
                        {
                          "Data": {
                            "ConsentId": "%s",
                            "Initiation": {
                              "InstructionIdentification": "INSTR-%s",
                              "EndToEndIdentification": "E2E-%s",
                              "RequestedExecutionDate": "%s",
                              "InstructedAmount": { "Amount": "%s", "Currency": "AED" },
                              "DebtorAccountId": "%s",
                              "CreditorName": "Durable Mode Creditor",
                              "CreditorAccount": { "SchemeName": "IBAN", "Identification": "%s" }
                            }
                          }
                        }
                        """.formatted(CONSENT, idempotencyKey, idempotencyKey, executionDate, amount, DEBTOR,
                        CREDITOR_IBAN));
    }


    @Test
    void shouldWireTheModeAdapterWithTheTransactionalOutbox() {
        assertThat(paymentTransactionPort).isInstanceOf(expectedPaymentAdapter());
        assertThat(paymentEventPort).isInstanceOf(TransactionalOutboxPaymentEventAdapter.class);
    }

    @Test
    void shouldCommitAggregateOutboxAndIdempotencyTogetherUnderTheBoundTenant() {
        double reservedBefore = reserved();
        String interactionId = UUID.randomUUID().toString();

        PaymentResult result;
        MDC.put("tenantId", "attacker");
        MDC.put("correlationId", interactionId);
        try {
            result = paymentInitiationUseCase.submitPayment(command(
                    "KEY-HAPPY", "{\"amount\":\"100.00\"}", null, DEBTOR, AMOUNT, interactionId
            ));
        } finally {
            MDC.remove("tenantId");
            MDC.remove("correlationId");
        }

        String paymentId = result.paymentId();
        assertThat(result.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS);
        assertThat(result.idempotencyReplay()).isFalse();
        assertThat(rows("open_finance.payment_transaction", "payment_id", paymentId)).isOne();
        assertThat(rows("open_finance.event_outbox", "aggregate_id", paymentId)).isOne();
        assertThat(rows("open_finance.payment_idempotency", "payment_id", paymentId)).isOne();
        assertThat(outboxText("tenant_id", paymentId))
                .as("the outbox tenant is the deployment binding, never the request MDC")
                .isEqualTo("tenant-it");
        assertThat(outboxText("correlation_id", paymentId))
                .as("the validated X-FAPI-Interaction-ID the filter put in MDC is the outbox correlation id")
                .isEqualTo(interactionId);
        assertThat(outboxText("jsonb_typeof(payload -> 'occurredAt')", paymentId)).isEqualTo("string");
        assertThat(outboxText("jsonb_typeof(payload -> 'requestedExecutionDate')", paymentId)).isEqualTo("null");
        assertThat(outboxText("jsonb_typeof(payload -> 'amount')", paymentId)).isEqualTo("number");
        assertThat(outboxText("payload ->> 'amount'", paymentId)).isEqualTo("100");
        assertThat(reserved() - reservedBefore).isEqualTo(1.0);
    }

    @Test
    void shouldWriteFutureDatedExecutionDateAsIsoStringWithoutAFundsHold() {
        LocalDate executionDate = LocalDate.now(ZoneOffset.UTC).plusDays(30);
        double reservedBefore = reserved();

        PaymentResult result = paymentInitiationUseCase.submitPayment(
                command("KEY-FUTURE", "{\"date\":\"" + executionDate + "\"}", executionDate)
        );

        assertThat(result.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(outboxText("jsonb_typeof(payload -> 'requestedExecutionDate')", result.paymentId()))
                .isEqualTo("string");
        assertThat(outboxText("payload ->> 'requestedExecutionDate'", result.paymentId()))
                .isEqualTo(executionDate.toString());
        assertThat(rows("open_finance.payment_idempotency", "payment_id", result.paymentId())).isOne();
        assertThat(reserved() - reservedBefore).isZero();
    }

    @Test
    void shouldReplaySameKeyAndPayloadWithoutASecondPaymentOrHold() {
        PaymentResult first = paymentInitiationUseCase.submitPayment(command("KEY-REPLAY", "{\"n\":1}", null));
        double reservedAfterFirst = reserved();

        PaymentResult replay = paymentInitiationUseCase.submitPayment(command("KEY-REPLAY", "{\"n\":1}", null));

        assertThat(replay.paymentId()).isEqualTo(first.paymentId());
        assertThat(replay.idempotencyReplay()).isTrue();
        assertThat(rows("open_finance.payment_transaction", "idempotency_key", "KEY-REPLAY")).isOne();
        assertThat(rows("open_finance.event_outbox", "aggregate_id", first.paymentId())).isOne();
        assertThat(reserved()).isEqualTo(reservedAfterFirst);
    }

    /**
     * XD-11: expires_at is only the retention floor. After it has passed, the binding still
     * replays the same request and refuses a different one; it is never rebound.
     */
    @Test
    void shouldReplayOrRefuseAfterTheRetentionFloorInsteadOfRebinding() {
        PaymentResult first = paymentInitiationUseCase.submitPayment(command("KEY-AGED", "{\"n\":2}", null));
        jdbc.update("""
                UPDATE open_finance.payment_idempotency
                SET created_at = created_at - INTERVAL '30 days', expires_at = expires_at - INTERVAL '30 days'
                WHERE idempotency_key = ? AND tpp_id = ?
                """, "KEY-AGED", TPP);
        double reservedAfterFirst = reserved();

        PaymentResult replay = paymentInitiationUseCase.submitPayment(command("KEY-AGED", "{\"n\":2}", null));

        assertThat(replay.paymentId()).isEqualTo(first.paymentId());
        assertThat(replay.idempotencyReplay()).isTrue();
        assertThatThrownBy(() -> paymentInitiationUseCase.submitPayment(command("KEY-AGED", "{\"n\":3}", null)))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");
        assertThat(rows("open_finance.payment_transaction", "idempotency_key", "KEY-AGED")).isOne();
        assertThat(rows("open_finance.payment_idempotency", "idempotency_key", "KEY-AGED")).isOne();
        assertThat(reserved()).isEqualTo(reservedAfterFirst);
    }

    /**
     * XD-11 and B-05: when the binding row is missing but its payment exists, a resubmission is
     * refused with 409 through the payment's UNIQUE (tpp_id, idempotency_key), never a 500, a
     * second payment or a rebinding. The refused attempt shares the TPP-scoped reservation
     * reference with the committed payment, so it must leave that payment's hold in place.
     */
    @Test
    void shouldRefuseResubmissionWhenTheBindingRowIsMissingAndKeepTheCommittedHold() {
        SubmitPaymentCommand fullBalance = command(
                "KEY-PURGE", "{\"n\":4}", null, LOW_BALANCE_DEBTOR, LOW_BALANCE, "ix-KEY-PURGE"
        );
        PaymentResult first = paymentInitiationUseCase.submitPayment(fullBalance);
        assertThat(first.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS);
        jdbc.update("DELETE FROM open_finance.payment_idempotency WHERE idempotency_key = ? AND tpp_id = ?",
                "KEY-PURGE", TPP);
        double reservedBefore = reserved();
        double releasedBefore = released();

        assertThatThrownBy(() -> paymentInitiationUseCase.submitPayment(fullBalance))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");

        assertThat(rows("open_finance.payment_transaction", "idempotency_key", "KEY-PURGE")).isOne();
        assertThat(rows("open_finance.payment_idempotency", "idempotency_key", "KEY-PURGE"))
                .as("the refused attempt does not rebind the key")
                .isZero();
        assertThat(reserved()).as("the refused attempt placed no new hold").isEqualTo(reservedBefore);
        assertThat(released()).as("the refused attempt released nothing").isEqualTo(releasedBefore);
        assertThat(fundsReservationPort.reserve(LOW_BALANCE_DEBTOR, new BigDecimal("0.01"), "AED", "PROBE-KEY-PURGE"))
                .as("the committed payment still holds the whole 50.00 balance")
                .isEqualTo(FundsReservationOutcome.INSUFFICIENT);
    }

    @Test
    void shouldAuditADeadLetterOncePerConsumerGroup() {
        UUID eventId = UUID.randomUUID();

        assertThat(dltAuditTrail.record(eventId, "payment-worker", "openfinance.command.payment-execution.v1",
                0, 7L, IllegalStateException.class.getName(), null)).isEqualTo(DltAuditOutcome.RECORDED);
        assertThat(dltAuditTrail.record(eventId, "payment-worker", "openfinance.command.payment-execution.v1",
                0, 7L, IllegalStateException.class.getName(), null)).isEqualTo(DltAuditOutcome.REDELIVERED);

        assertThat(rows("open_finance.event_dlt_audit", "event_id::text", eventId.toString())).isOne();
    }

    private double reserved() {
        return reservationOutcomes("reserved");
    }

    private double released() {
        return reservationOutcomes("released");
    }

    private double reservationOutcomes(String outcome) {
        return meterRegistry.get(RESERVATION_METER).tag("outcome", outcome).counter().count();
    }

    private int rows(String table, String column, String value) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value
        );
    }

    private String outboxText(String expression, String paymentId) {
        return jdbc.queryForObject(
                "SELECT " + expression + " FROM open_finance.event_outbox WHERE aggregate_id = ?",
                String.class,
                paymentId
        );
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static SubmitPaymentCommand command(String idempotencyKey, String rawPayload, LocalDate executionDate) {
        return command(idempotencyKey, rawPayload, executionDate, DEBTOR, AMOUNT, "ix-" + idempotencyKey);
    }

    private static SubmitPaymentCommand command(
            String idempotencyKey,
            String rawPayload,
            LocalDate executionDate,
            String debtorAccountId,
            BigDecimal amount,
            String interactionId
    ) {
        return new SubmitPaymentCommand(
                TPP,
                idempotencyKey,
                CONSENT,
                new PaymentInitiation(
                        "INSTR-" + idempotencyKey,
                        "E2E-" + idempotencyKey,
                        debtorAccountId,
                        amount,
                        "AED",
                        "IBAN",
                        CREDITOR_IBAN,
                        "Durable Mode Creditor",
                        executionDate
                ),
                interactionId,
                rawPayload,
                "detached-signature"
        );
    }

    /**
     * The consent these ITs initiate against. It replaces the seeded fixture adapter for the test
     * only; the deployable provider's consent posture is asserted by
     * OpenFinanceProviderApplicationIntegrationTest.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class DurableModeConsent {

        @Bean
        @Primary
        PaymentConsentPort durableModeConsentPort() {
            PaymentConsent consent = new PaymentConsent(
                    CONSENT,
                    PaymentConsentStatus.AUTHORIZED,
                    new BigDecimal("999999999999999.9999"),
                    "AED",
                    PaymentConsent.hashPayee(CREDITOR_IBAN),
                    Instant.parse("2099-12-31T00:00:00Z")
            );
            return consentId -> CONSENT.equals(consentId) ? Optional.of(consent) : Optional.empty();
        }
    }

    @SpringBootTest(
            classes = {OpenFinanceProviderApplication.class, DurableModeConsent.class},
            webEnvironment = SpringBootTest.WebEnvironment.MOCK,
            properties = {
                    "spring.profiles.active=open-finance-provider",
                    "open-finance.persistence.mode=jdbc",
                    "open-finance.cache.idempotency-enabled=false",
                    "open-finance.kafka.payment-execution.enabled=false",
                    "open-finance.tenant.id=tenant-it",
                    "open-finance.funds.reservation.mode=simulator",
                    "management.opentelemetry.tracing.export.otlp.enabled=false",
                    "management.otlp.metrics.export.enabled=false"
            }
    )
    static class JdbcMode extends PaymentInitiationDurableModeIntegrationTest {

        @Override
        Class<? extends PaymentTransactionPort> expectedPaymentAdapter() {
            return JdbcPaymentTransactionAdapter.class;
        }
    }

    @SpringBootTest(
            classes = {OpenFinanceProviderApplication.class, DurableModeConsent.class},
            webEnvironment = SpringBootTest.WebEnvironment.MOCK,
            properties = {
                    "spring.profiles.active=open-finance-provider",
                    "open-finance.persistence.mode=jpa",
                    "open-finance.cache.idempotency-enabled=false",
                    "open-finance.kafka.payment-execution.enabled=false",
                    "open-finance.tenant.id=tenant-it",
                    "open-finance.funds.reservation.mode=simulator",
                    "management.opentelemetry.tracing.export.otlp.enabled=false",
                    "management.otlp.metrics.export.enabled=false"
            }
    )
    static class JpaMode extends PaymentInitiationDurableModeIntegrationTest {

        @Override
        Class<? extends PaymentTransactionPort> expectedPaymentAdapter() {
            return JpaPaymentTransactionAdapter.class;
        }
    }
}
