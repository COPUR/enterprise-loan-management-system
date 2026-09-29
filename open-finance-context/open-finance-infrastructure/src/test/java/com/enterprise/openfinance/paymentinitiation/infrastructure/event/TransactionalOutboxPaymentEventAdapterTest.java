package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxEntity;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxJpaRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class TransactionalOutboxPaymentEventAdapterTest {

    private static final Pattern AMOUNT_LITERAL = Pattern.compile("\"amount\":([^,}]+)");
    private static final String CANDIDATE_FIXTURE =
            "contracts/events/open-finance/examples/payment-submitted-v1.outbox-candidate.json";

    @Test
    void shouldWriteVersionedContractAndTraceMetadata() {
        EventOutboxJpaRepository repository = mock(EventOutboxJpaRepository.class);
        TransactionalOutboxPaymentEventAdapter adapter = new TransactionalOutboxPaymentEventAdapter(
                repository,
                transaction -> new OutboxEventMetadata("tenant-1", "corr-1", "cause-1", "trace-1")
        );
        PaymentTransaction payment = payment();
        var submitted = payment.submittedEvent();

        adapter.publishSubmitted(submitted);

        ArgumentCaptor<EventOutboxEntity> captor = ArgumentCaptor.forClass(EventOutboxEntity.class);
        verify(repository).saveAndFlush(captor.capture());
        EventOutboxEntity event = captor.getValue();
        assertThat(event.getId()).isEqualTo(event.getIdempotencyKey());
        assertThat(event.getId()).isEqualTo(submitted.eventId());
        assertThat(event.getAggregateType()).isEqualTo("payment");
        assertThat(event.getAggregateId()).isEqualTo(payment.paymentId());
        assertThat(event.getEventType()).isEqualTo("PaymentSubmitted");
        assertThat(event.getContractName()).isEqualTo("openfinance.payment-submitted");
        assertThat(event.getContractVersion()).isEqualTo("1");
        assertThat(event.getPayload()).containsEntry(
                "creditorAccountIdentification",
                "AE120001000000123456789"
        );
        assertThat(event.getTenantId()).isEqualTo("tenant-1");
        assertThat(event.getCorrelationId()).isEqualTo("corr-1");
        assertThat(event.getTraceparent()).isEqualTo("trace-1");
    }

    @Test
    void shouldTreatARepeatedPaymentEventAsAnIdempotentNoOp() {
        EventOutboxJpaRepository repository = mock(EventOutboxJpaRepository.class);
        PaymentTransaction payment = payment();
        when(repository.existsById(payment.submittedEvent().eventId()))
                .thenReturn(true);
        TransactionalOutboxPaymentEventAdapter adapter = new TransactionalOutboxPaymentEventAdapter(
                repository,
                transaction -> new OutboxEventMetadata("tenant-1", "corr-1", null, null)
        );

        adapter.publishSubmitted(payment.submittedEvent());

        verify(repository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void shouldBuildContractPayloadWithIsoStringsAndPlainAmount() {
        Map<String, Object> payload = payloadOf(
                payment(new BigDecimal("100.00"), LocalDate.parse("2026-08-03"))
        );

        assertThat(payload.values())
                .as("the candidate holds only String, BigDecimal and null values")
                .allSatisfy(value -> assertThat(value == null
                        || value instanceof String
                        || value instanceof BigDecimal).isTrue());
        assertThat(payload.get("occurredAt")).isEqualTo("2026-08-02T10:00:00Z");
        assertThat(payload.get("requestedExecutionDate")).isEqualTo("2026-08-03");
        assertThat(payload.get("amount")).isInstanceOfSatisfying(BigDecimal.class, amount -> {
            assertThat(amount.scale()).isNotNegative();
            assertThat(amount.toString()).isEqualTo("100");
        });

        Map<String, Object> undated = payloadOf(payment(new BigDecimal("100.00"), null));

        assertThat(undated).containsEntry("requestedExecutionDate", null);
    }

    @Test
    void shouldSerializeAsContractJsonUnderHibernateDefaultMapper() throws Exception {
        ObjectMapper hibernateDefault = hibernateDefaultMapper();

        String dated = hibernateDefault.writeValueAsString(payloadOf(
                payment(new BigDecimal("100.00"), LocalDate.parse("2026-08-03"))
        ));
        JsonNode json = hibernateDefault.readTree(dated);

        assertThat(json.get("occurredAt").isTextual()).isTrue();
        assertThat(json.get("occurredAt").asText()).isEqualTo("2026-08-02T10:00:00Z");
        assertThat(json.get("requestedExecutionDate").isTextual()).isTrue();
        assertThat(json.get("requestedExecutionDate").asText()).isEqualTo("2026-08-03");
        assertThat(json.get("amount").isNumber()).isTrue();
        assertThat(amountLiteral(dated)).isEqualTo("100");

        String undated = hibernateDefault.writeValueAsString(payloadOf(
                payment(new BigDecimal("123456789012345.6789"), null)
        ));

        assertThat(hibernateDefault.readTree(undated).get("requestedExecutionDate").isNull()).isTrue();
        assertThat(amountLiteral(undated)).isEqualTo("123456789012345.6789");
    }

    @Test
    void shouldMatchContractCandidateFixtureFieldNamesAndTypes() throws Exception {
        // Fail, never skip: a moved fixture or a lost property must not turn contract drift green (XD-02).
        String repositoryRoot = System.getProperty("openfinance.repositoryRoot");
        assertThat(repositoryRoot)
                .as("openfinance.repositoryRoot, set by the Gradle test task")
                .isNotBlank();
        Path fixture = Path.of(repositoryRoot).resolve(CANDIDATE_FIXTURE);
        assertThat(fixture)
                .as("contract fixture " + CANDIDATE_FIXTURE + " published by the contract owner (XD-02)")
                .isRegularFile();
        ObjectMapper hibernateDefault = hibernateDefaultMapper();

        JsonNode expected = hibernateDefault.readTree(Files.readString(fixture));
        JsonNode actual = hibernateDefault.readTree(hibernateDefault.writeValueAsString(payloadOf(
                payment(new BigDecimal("123456789012345.6789"), LocalDate.parse("2026-08-04"))
        )));

        assertThat(fieldNames(actual)).isEqualTo(fieldNames(expected));
        assertThat(nodeTypes(actual)).isEqualTo(nodeTypes(expected));
    }

    private static Map<String, Object> payloadOf(PaymentTransaction payment) {
        EventOutboxJpaRepository repository = mock(EventOutboxJpaRepository.class);
        new TransactionalOutboxPaymentEventAdapter(
                repository,
                transaction -> new OutboxEventMetadata("tenant-1", "corr-1", null, null)
        ).publishSubmitted(payment.submittedEvent());
        ArgumentCaptor<EventOutboxEntity> captor = ArgumentCaptor.forClass(EventOutboxEntity.class);
        verify(repository).saveAndFlush(captor.capture());
        return captor.getValue().getPayload();
    }

    /**
     * The mapper Hibernate 7.2 builds when no FormatMapper is configured: {@code new
     * JacksonJsonFormatMapper()} registers only service-loaded modules on a default mapper.
     */
    private static ObjectMapper hibernateDefaultMapper() {
        return new ObjectMapper().registerModules(
                ObjectMapper.findModules(JacksonJsonFormatMapper.class.getClassLoader())
        );
    }

    private static String amountLiteral(String json) {
        Matcher matcher = AMOUNT_LITERAL.matcher(json);
        assertThat(matcher.find()).as("amount literal in %s", json).isTrue();
        return matcher.group(1);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static Map<String, String> nodeTypes(JsonNode node) {
        Map<String, String> types = new TreeMap<>();
        node.fields().forEachRemaining(field -> types.put(field.getKey(), field.getValue().getNodeType().name()));
        return types;
    }

    private static PaymentTransaction payment() {
        return payment(new BigDecimal("100.00"), null);
    }

    private static PaymentTransaction payment(BigDecimal amount, LocalDate requestedExecutionDate) {
        Instant now = Instant.parse("2026-08-02T10:00:00Z");
        PaymentInitiation initiation = new PaymentInitiation(
                "instruction-1", "end-to-end-1", "debtor-1", amount,
                "AED", "IBAN", "AE120001000000123456789", "Private Person", requestedExecutionDate
        );
        return PaymentTransaction.create(
                "consent-1", "tpp-1", "key-1",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, initiation, now
        );
    }
}
