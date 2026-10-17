package com.bank.parity.events;

import com.bank.parity.json.ExactJson;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Section 2.3: events.yaml maps both sides' recordings to one neutral shape, strictly. */
class EventMappingTest {

    private static final Path FIXTURE = Path.of("src/test/resources/events-fixture/events.yaml");
    private static JsonNode json(String raw) {
        return ExactJson.parse(raw);
    }

    /** The Jackson bean view of the monolith's LoanDisbursedEvent, as the oracle recorder sends it (section 2.1). */
    private static final RecordedEvent MONOLITH_DISBURSED = new RecordedEvent(18, "registered", "LoanDisbursedEvent",
            "Loan", "LOAN-M-1", json("{\"loanId\":{\"value\":\"LOAN-M-1\",\"empty\":false},"
                    + "\"customerId\":{\"value\":\"CUST-12345678\"},"
                    + "\"principalAmount\":{\"amount\":10000.00,\"currency\":\"USD\"},"
                    + "\"disbursementDate\":\"2026-10-17\"}"));

    /** The service's outbox envelope for the same fact (F9). */
    private static final RecordedEvent SERVICE_DISBURSED = new RecordedEvent(7, "outbox", "Lending.Loan.Disbursed.v1",
            "Loan", "LOAN-S-9", json("{\"eventId\":\"e1\",\"eventType\":\"Lending.Loan.Disbursed.v1\","
                    + "\"aggregateId\":\"LOAN-S-9\",\"data\":{\"loanId\":\"LOAN-S-9\",\"customerId\":\"CUST-12345678\","
                    + "\"principalAmount\":{\"amount\":\"10000.00\",\"currency\":\"USD\"},\"disbursementDate\":\"2026-10-17\"}}"));

    @Test
    void loadsTheMappingWithItsContextsBasesAndKeys() {
        EventMapping mapping = EventMapping.load(FIXTURE);

        assertThat(mapping.compareIn()).containsExactly("loan", "customer", "risk");
        assertThat(mapping.compares("loan")).isTrue();
        assertThat(mapping.compares("payment")).isFalse();
        assertThat(mapping.events()).containsKeys("loanDisbursed", "creditReserved", "riskAssessed");
        EventMapping.Spec disbursed = mapping.events().get("loanDisbursed");
        assertThat(disbursed.monolith().type()).isEqualTo("LoanDisbursedEvent");
        assertThat(disbursed.monolith().basis()).isEqualTo("registered");
        assertThat(disbursed.service().type()).isEqualTo("Lending.Loan.Disbursed.v1");
        assertThat(disbursed.fields()).containsKeys("customerId", "principalAmount", "currency", "disbursementDate");
        assertThat(mapping.events().get("creditReserved").monolith().basis()).isEqualTo("published");
        assertThat(mapping.events().get("riskAssessed").monolith()).as("monolith: none").isNull();
        assertThat(mapping.nameOf(Origin.SERVICE, "Risk.RiskAssessment.Assessed.v1")).contains("riskAssessed");
        assertThat(mapping.nameOf(Origin.MONOLITH, "Nope")).isEmpty();
    }

    @Test
    void unknownKeysDuplicateTypesAndUnknownConversionsAreRefused() {
        assertThatThrownBy(() -> EventMapping.load(Path.of("src/test/resources/events-invalid/unknown-key.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("field");
        assertThatThrownBy(() -> EventMapping.load(Path.of("src/test/resources/events-invalid/duplicate-type.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("LoanDisbursedEvent");
        assertThatThrownBy(() -> EventMapping.load(Path.of("src/test/resources/events-invalid/bad-as.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("integer").hasMessageContaining("decimal");
    }

    /**
     * A context whose monolith side has no event class at all (the open-finance oracle's capabilities) is declared
     * {@code monolithEmitsNone}: its service events are compared against nothing. It must be a compared context,
     * and no event of the mapping may claim a monolith type for it (checked per event, not per context: a
     * monolith-silent event is simply {@code monolith: none}).
     */
    @Test
    void aContextMayDeclareThatItsMonolithEmitsNothing() {
        EventMapping mapping = EventMapping.load(Path.of("src/test/resources/events-fixture/monolith-none.yaml"));

        assertThat(mapping.monolithEmitsNone("openfinance")).isTrue();
        assertThat(mapping.monolithEmitsNone("loan")).isFalse();
        assertThat(mapping.monolithEmitsNoneIn()).containsExactly("openfinance");
        assertThat(mapping.forSelfParity().monolithEmitsNone("openfinance")).as("kept for an oracle's self-parity run").isTrue();
        assertThatThrownBy(() -> EventMapping.load(Path.of("src/test/resources/events-invalid/monolith-none-not-compared.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("openfinance").hasMessageContaining("compareIn");
        assertThatThrownBy(() -> EventMapping.load(Path.of("src/test/resources/events-invalid/monolith-none-not-compared.yaml"),
                Set.of("loan", "openfinance"))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("compareIn");
    }

    @Test
    void compareInMustNameKnownContexts() {
        assertThatThrownBy(() -> EventMapping.load(FIXTURE, Set.of("loan", "customer")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("risk");
        assertThat(EventMapping.load(FIXTURE, Set.of("loan", "customer", "risk", "payment")).compareIn()).hasSize(3);
    }

    @Test
    void aRecordedMonolithEventAndAServiceEnvelopeMapToTheSameNeutralEvent() {
        EventMapping mapping = EventMapping.load(FIXTURE);

        EventMapping.Mapped m = mapping.map(Origin.MONOLITH, List.of(MONOLITH_DISBURSED));
        EventMapping.Mapped s = mapping.map(Origin.SERVICE, List.of(SERVICE_DISBURSED));

        assertThat(m.unmappedTypes()).isEmpty();
        assertThat(s.unmappedTypes()).isEmpty();
        NeutralEvent me = m.events().getFirst();
        NeutralEvent se = s.events().getFirst();
        assertThat(me.name()).isEqualTo("loanDisbursed");
        assertThat(me.key()).isEqualTo("LOAN-M-1");
        assertThat(se.key()).isEqualTo("LOAN-S-9");
        assertThat(me.fields()).isEqualTo(se.fields());
        // as: decimal keeps the scale as a plain string, whatever the JSON type was
        assertThat(me.fields().get("principalAmount").asText()).isEqualTo("10000.00");
        assertThat(me.seq()).isEqualTo(18L);
        assertThat(me.basis()).isEqualTo("registered");
    }

    @Test
    void decimalConversionKeepsScaleSoADifferentScaleStaysADifference() {
        EventMapping mapping = EventMapping.load(FIXTURE);
        RecordedEvent wider = new RecordedEvent(8, "outbox", "Lending.Loan.Disbursed.v1", "Loan", "LOAN-S-9",
                json("{\"aggregateId\":\"LOAN-S-9\",\"data\":{\"customerId\":\"CUST-12345678\","
                        + "\"principalAmount\":{\"amount\":\"10000.0000\",\"currency\":\"USD\"},\"disbursementDate\":\"2026-10-17\"}}"));

        NeutralEvent me = mapping.map(Origin.MONOLITH, List.of(MONOLITH_DISBURSED)).events().getFirst();
        NeutralEvent se = mapping.map(Origin.SERVICE, List.of(wider)).events().getFirst();

        assertThat(me.fields().get("principalAmount")).isNotEqualTo(se.fields().get("principalAmount"));
        assertThat(se.fields().get("principalAmount").asText()).isEqualTo("10000.0000");
    }

    @Test
    void typesOutsideTheMappingAreReportedNeverSkippedAndAMonolithSilentEventMapsOnTheServiceOnly() {
        EventMapping mapping = EventMapping.load(FIXTURE);
        RecordedEvent stray = new RecordedEvent(19, "registered", "LoanApprovedEvent", "Loan", "LOAN-M-1", json("{}"));
        RecordedEvent risk = new RecordedEvent(3, "outbox", "Risk.RiskAssessment.Assessed.v1", "RiskAssessment", "RA-1",
                json("{\"aggregateId\":\"RA-1\",\"data\":{\"decision\":\"ALLOW\"}}"));

        EventMapping.Mapped m = mapping.map(Origin.MONOLITH, List.of(MONOLITH_DISBURSED, stray));
        EventMapping.Mapped s = mapping.map(Origin.SERVICE, List.of(risk));

        assertThat(m.events()).hasSize(1);
        assertThat(m.unmappedTypes()).containsExactly("LoanApprovedEvent");
        assertThat(s.events()).singleElement().satisfies(e -> {
            assertThat(e.name()).isEqualTo("riskAssessed");
            assertThat(e.key()).isEqualTo("RA-1");
            assertThat(e.fields()).isEmpty();
        });
        // a field the payload lacks is absent from the neutral event, so the comparator reports it
        RecordedEvent partial = new RecordedEvent(20, "registered", "LoanDisbursedEvent", "Loan", "LOAN-M-2",
                json("{\"loanId\":{\"value\":\"LOAN-M-2\"},\"customerId\":{\"value\":\"C\"}}"));
        assertThat(mapping.map(Origin.MONOLITH, List.of(partial)).events().getFirst().fields())
                .containsOnlyKeys("customerId");
    }

    /**
     * An oracle's self-parity run has the monolith on both sides: the "services" window then holds monolith
     * class names, so the service side of every mapping is the monolith side, and events the monolith never
     * emits drop out (they could only be ADDED, which a copy of the monolith cannot be).
     */
    @Test
    void forSelfParityMapsTheServiceSideLikeTheMonolithAndDropsMonolithSilentEvents() {
        EventMapping mapping = EventMapping.load(FIXTURE);
        EventMapping self = mapping.forSelfParity();

        assertThat(self.events()).containsOnlyKeys("loanDisbursed", "creditReserved");
        assertThat(self.compareIn()).isEqualTo(mapping.compareIn());
        RecordedEvent recorded = new RecordedEvent(3, "registered", "LoanDisbursedEvent", "Loan", "LOAN-1",
                ExactJson.parse("{\"loanId\":{\"value\":\"LOAN-1\"},\"customerId\":{\"value\":\"CUST-1\"},"
                        + "\"principalAmount\":{\"amount\":10000.00,\"currency\":\"USD\"},\"disbursementDate\":\"2026-10-17\"}"));

        EventMapping.Mapped asService = self.map(Origin.SERVICE, List.of(recorded));
        EventMapping.Mapped asMonolith = self.map(Origin.MONOLITH, List.of(recorded));

        assertThat(asService.unmappedTypes()).isEmpty();
        assertThat(asService.events()).hasSize(1);
        assertThat(asService.events().getFirst().asJson()).isEqualTo(asMonolith.events().getFirst().asJson());
        assertThat(asService.events().getFirst().fields().get("principalAmount").asText()).isEqualTo("10000.00");
        // the real mapping still refuses a monolith class name on the services side
        assertThat(mapping.map(Origin.SERVICE, List.of(recorded)).unmappedTypes()).containsExactly("LoanDisbursedEvent");
    }
}
