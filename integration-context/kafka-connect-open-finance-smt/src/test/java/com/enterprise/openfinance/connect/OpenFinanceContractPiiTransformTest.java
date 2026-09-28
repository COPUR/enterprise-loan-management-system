package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.common.internals.Plugin;
import org.apache.kafka.common.metrics.Metrics;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.source.SourceRecord;
import org.apache.kafka.connect.transforms.Transformation;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class OpenFinanceContractPiiTransformTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String EVENT_ID = "3f1c2b7a-8d4e-4f6a-9b2c-1e5d7a9c3b40";
    private static final String OTHER_EVENT_ID = "9a7e5c3b-1d2f-4e6a-8b0c-2d4f6a8c0e12";
    private static final String PAYMENT_CONTRACT = "openfinance.payment-submitted";
    private static final String UNKNOWN_CONTRACT = "openfinance.unknown";
    private static final String APPROVER_EMAIL = "approver@example.com";
    // Distinctive payload values that must never reach an exception message or stack trace (HLD 11.5).
    private static final String GUARD_IBAN = "AE070331234567890123456";
    private static final String GUARD_CUSTOMER_ID = "CUST-7781-GUARD";
    private static final String GUARD_AMOUNT = "123456789012345.6789";
    private static final String GUARD_PAYLOAD = "{\"paymentId\":\"PAY-1\",\"customerId\":\"" + GUARD_CUSTOMER_ID
            + "\",\"amount\":" + GUARD_AMOUNT + ",\"debtorAccountId\":\"" + GUARD_IBAN + "\"}";

    private final OpenFinanceContractPiiTransform<SourceRecord> transform =
            new OpenFinanceContractPiiTransform<>();

    @AfterEach
    void closeTransform() {
        transform.close();
    }

    @Test
    void shouldEnforceContractAndSanitizeNestedPiiBeforePublication() throws Exception {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,status,amount,currency",
                "masked.fields", "creditorAccountIdentification,customerEmail",
                "excluded.fields", "creditorName,internalRiskScore",
                "field.renames", "creditorAccountIdentification:creditorAccountReference",
                "mask.replacement", "[REDACTED]"
        ));

        SourceRecord result = transform.apply(record("openfinance.payment-submitted", "1", """
                {
                  "paymentId": "PAY-1",
                  "status": "ACCEPTED",
                  "amount": 100.00,
                  "currency": "AED",
                  "creditorName": "Private Person",
                  "creditorAccountIdentification": "AE120001000000123456789",
                  "internalRiskScore": 91,
                  "party": {"customerEmail": "person@example.com"}
                }
                """));

        JsonNode payload = OBJECT_MAPPER.readTree(payload(result));
        assertThat(payload.has("creditorAccountIdentification")).isFalse();
        assertThat(payload.path("creditorAccountReference").asText()).isEqualTo("[REDACTED]");
        assertThat(payload.path("party").path("customerEmail").asText()).isEqualTo("[REDACTED]");
        assertThat(payload.has("creditorName")).isFalse();
        assertThat(payload.has("internalRiskScore")).isFalse();
        assertThat(payload.path("paymentId").asText()).isEqualTo("PAY-1");
    }

    @Test
    void shouldPreserveExactAmountTextThroughContractTransform() {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,amount",
                "masked.fields", "debtorAccountId",
                "field.renames", "debtorAccountId:debtorAccountReference"
        ));

        SourceRecord result = transform.apply(record("openfinance.payment-submitted", "1", """
                {"tppId": "TPP-0001", "amount": 123456789012345.6789, "charges": {"amount": 100.10},
                 "paymentId": "PAY-9F2C4D7E", "debtorAccountId": "AE000000000000000000001"}
                """));

        String payload = payload(result);
        assertThat(payload)
                .contains("\"amount\":123456789012345.6789")
                .contains("\"charges\":{\"amount\":100.10}")
                .contains("\"debtorAccountReference\":\"[REDACTED]\"")
                .doesNotContain("AE000000000000000000001");
    }

    @Test
    void shouldRejectUnapprovedContractVersion() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));

        assertThatThrownBy(() -> transform.apply(record(
                "openfinance.payment-submitted", "2", "{\"paymentId\":\"PAY-1\"}")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("Contract is not allowed");
    }

    @Test
    void shouldRejectPayloadMissingRequiredContractField() {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,status"
        ));

        assertThatThrownBy(() -> transform.apply(record(
                "openfinance.payment-submitted", "1", "{\"paymentId\":\"PAY-1\"}")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("status");
    }

    @Test
    void shouldFailClosedWhenExcludedRenameSourceLeavesRequiredExternalFieldMissing() {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,debtorAccountReference",
                "excluded.fields", "debtorAccountId",
                "field.renames", "debtorAccountId:debtorAccountReference"
        ));

        assertThatThrownBy(() -> transform.apply(record(
                "openfinance.payment-submitted",
                "1",
                "{\"paymentId\":\"PAY-1\",\"debtorAccountId\":\"AE120001000000123456789\"}"
        )))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("debtorAccountReference")
                .hasMessageNotContaining("AE120001000000123456789");
    }

    @Test
    void shouldPassTombstonesThroughUnchanged() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));
        SourceRecord tombstone = new SourceRecord(
                Map.of("server", "opf"),
                Map.of("lsn", 1L),
                "opf.open_finance.event_outbox",
                null,
                null
        );

        assertThat(transform.apply(tombstone)).isSameAs(tombstone);
    }

    @Test
    void shouldPassDeleteEnvelopeThroughUnchanged() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));
        Schema envelopeSchema = SchemaBuilder.struct()
                .field("after", SchemaBuilder.struct().optional().build())
                .build();
        Struct envelope = new Struct(envelopeSchema).put("after", null);
        SourceRecord deleteRecord = sourceRecord(envelopeSchema, envelope);

        assertThat(transform.apply(deleteRecord)).isSameAs(deleteRecord);
    }

    @Test
    void shouldRejectSchemalessAndMalformedEnvelopeRecords() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));
        SourceRecord schemaless = new SourceRecord(
                Map.of("server", "opf"), Map.of("lsn", 1L),
                "opf.open_finance.event_outbox", null, Map.of("after", Map.of())
        );

        assertThatThrownBy(() -> transform.apply(schemaless))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("schema-based");

        Schema envelopeSchema = SchemaBuilder.struct()
                .field("after", Schema.STRING_SCHEMA)
                .build();
        Struct envelope = new Struct(envelopeSchema).put("after", "not-a-struct");
        assertThatThrownBy(() -> transform.apply(sourceRecord(envelopeSchema, envelope)))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("after struct");
    }

    @Test
    void shouldRejectMalformedAndNonObjectPayloads() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));

        assertThatThrownBy(() -> transform.apply(record(
                "openfinance.payment-submitted", "1", "{bad-json")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("not valid JSON");
        assertThatThrownBy(() -> transform.apply(record(
                "openfinance.payment-submitted", "1", "[1,2,3]")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("JSON object");
    }

    @Test
    void shouldMaskPiiInsideArraysAndRejectMissingOutboxMetadata() throws Exception {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "masked.fields", "customerEmail"
        ));

        SourceRecord result = transform.apply(record(
                "openfinance.payment-submitted", "1",
                "{\"parties\":[{\"customerEmail\":\"person@example.com\"},null]}"));
        assertThat(OBJECT_MAPPER.readTree(payload(result))
                .path("parties").get(0).path("customerEmail").asText())
                .isEqualTo("[REDACTED]");

        assertThatThrownBy(() -> transform.apply(record(" ", "1", "{}")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("contract_name");
    }

    @Test
    void shouldRejectInvalidRenamePolicy() {
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "field.renames", "invalid-mapping"
        )))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("Invalid field rename mapping");
    }

    @Test
    void shouldRejectEnvelopeMissingRequiredOutboxColumn() {
        transform.configure(Map.of("allowed.contracts", "openfinance.payment-submitted:1"));
        Schema afterSchema = SchemaBuilder.struct()
                .field("contract_version", Schema.STRING_SCHEMA)
                .field("payload", Schema.STRING_SCHEMA)
                .build();
        Struct after = new Struct(afterSchema)
                .put("contract_version", "1")
                .put("payload", "{}");
        Schema envelopeSchema = SchemaBuilder.struct().field("after", afterSchema).build();
        Struct envelope = new Struct(envelopeSchema).put("after", after);

        assertThatThrownBy(() -> transform.apply(sourceRecord(envelopeSchema, envelope)))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("contract_name");
    }

    /**
     * An approved entry drops exactly the record at its (event id, LSN); the outbox row itself stays
     * in PostgreSQL. The LSN comes from the envelope's source block, or from the source offset when
     * the envelope carries none.
     */
    @Test
    void shouldDropOnlyApprovedQuarantinedEventAtItsLsn() {
        configureQuarantine(EVENT_ID.toUpperCase(Locale.ROOT) + "|42|CHG-1001");

        assertThat(transform.apply(outboxRecord(EVENT_ID, 42L, 7L, UNKNOWN_CONTRACT, "{}"))).isNull();
        assertThat(transform.apply(outboxRecord(EVENT_ID, null, 42L, UNKNOWN_CONTRACT, "{}"))).isNull();
        assertThat(transform.apply(outboxRecord(EVENT_ID, 0L, 42L, UNKNOWN_CONTRACT, "{}")))
                .as("an unset source LSN falls back to the offset")
                .isNull();
        assertThatThrownBy(() -> transform.apply(outboxRecord(OTHER_EVENT_ID, 42L, 42L, UNKNOWN_CONTRACT, "{}")))
                .as("another event at the approved LSN")
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("Contract is not allowed");
    }

    /**
     * The match needs the exact LSN. A resnapshot re-emits the row at a new LSN, so the entry stops
     * matching and the task fails closed again; the envelope LSN wins over a stale offset LSN.
     */
    @Test
    void shouldNotDropSameEventIdAtDifferentLsn() {
        configureQuarantine(EVENT_ID + "|42|CHG-1001");

        assertThatThrownBy(() -> transform.apply(outboxRecord(EVENT_ID, 43L, 43L, UNKNOWN_CONTRACT, "{}")))
                .isInstanceOf(DataException.class)
                .hasMessage("Contract is not allowed: " + UNKNOWN_CONTRACT + ":1 [eventId=" + EVENT_ID + ", lsn=43]");
        assertThatThrownBy(() -> transform.apply(outboxRecord(EVENT_ID, 43L, 42L, UNKNOWN_CONTRACT, "{}")))
                .isInstanceOf(DataException.class)
                .hasMessageEndingWith("[eventId=" + EVENT_ID + ", lsn=43]");
        assertThatThrownBy(() -> transform.apply(outboxRecord(EVENT_ID + "0", 42L, 42L, UNKNOWN_CONTRACT, "{}")))
                .as("an id that is not a canonical UUID never matches")
                .isInstanceOf(DataException.class)
                .hasMessageEndingWith("[lsn=42]");
        SourceRecord located = outboxRecord(EVENT_ID, null, 42L, UNKNOWN_CONTRACT, "{}");
        SourceRecord withoutLsn = new SourceRecord(Map.of("server", "opf"), Map.of(), located.topic(),
                located.keySchema(), located.key(), located.valueSchema(), located.value());
        assertThatThrownBy(() -> transform.apply(withoutLsn))
                .as("a record without an LSN never matches")
                .isInstanceOf(DataException.class)
                .hasMessageEndingWith("[eventId=" + EVENT_ID + "]");
    }

    static Stream<Arguments> invalidQuarantineEntries() {
        String valid = EVENT_ID + "|42|CHG-1001";
        return Stream.of(
                Arguments.of("non-UUID event id", "PAY-9F2C4D7E|42|CHG-1001"),
                Arguments.of("lsn 0", EVENT_ID + "|0|CHG-1001"),
                Arguments.of("non-numeric lsn", EVENT_ID + "|0/16B3748|CHG-1001"),
                Arguments.of("lsn beyond Long.MAX_VALUE", EVENT_ID + "|9223372036854775808|CHG-1001"),
                Arguments.of("space in approval ref", EVENT_ID + "|42|CHG 1001"),
                Arguments.of("'@' in approval ref", EVENT_ID + "|42|" + APPROVER_EMAIL),
                Arguments.of("approval ref too short", EVENT_ID + "|42|CH"),
                Arguments.of("approval ref not starting alphanumeric", EVENT_ID + "|42|-CHG-1001"),
                Arguments.of("missing approval ref", EVENT_ID + "|42"),
                Arguments.of("empty entry", valid + ",,"),
                Arguments.of("duplicate (eventId, lsn)", valid + "," + EVENT_ID.toUpperCase(Locale.ROOT) + "|42|CHG-1002"),
                Arguments.of("51 entries", entries(51))
        );
    }

    /**
     * Entries are validated by the ConfigDef, so a connector PUT fails before the task starts. The
     * error names the entry position only, never its content.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidQuarantineEntries")
    void shouldRejectInvalidQuarantineEntries(String reason, String entries) {
        Map<String, String> config = Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "quarantine.entries", entries);

        assertThatThrownBy(() -> transform.configure(config))
                .as(reason)
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("quarantine.entries")
                .hasMessageNotContainingAny(APPROVER_EMAIL, EVENT_ID, "PAY-9F2C4D7E");
        List<String> errors = transform.config().validateAll(config).get("quarantine.entries").errorMessages();
        assertThat(errors).as(reason).isNotEmpty();
    }

    @Test
    void shouldRejectNullQuarantineEntries() {
        Map<String, Object> config = new HashMap<>();
        config.put("allowed.contracts", "openfinance.payment-submitted:1");
        config.put("quarantine.entries", null);

        assertThatThrownBy(() -> transform.configure(config))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("must be a list of entries");
    }

    @Test
    void shouldAcceptQuarantineEntriesAtTheirBounds() {
        assertThat(transform.config().configKeys().get("quarantine.entries").validator)
                .hasToString("at most 50 distinct <eventId>|<lsn>|<approvalRef> entries");
        configureQuarantine(entries(50));
        configureQuarantine(EVENT_ID.toUpperCase(Locale.ROOT) + "|9223372036854775807|INC-2026.09:change_1");

        assertThat(transform.apply(outboxRecord(EVENT_ID, Long.MAX_VALUE, 1L, UNKNOWN_CONTRACT, "{}"))).isNull();
    }

    /** Violations carry the event id and LSN for triage, never payload values (HLD 11.5). */
    @Test
    void shouldIdentifyEventAndLsnButNotPayloadInViolations() {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,status"
        ));
        String payload = "{\"paymentId\":\"PAY-9F2C4D7E\",\"debtorAccountId\":\"AE000000000000000000001\"}";

        assertThatThrownBy(() -> transform.apply(outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT, payload)))
                .isInstanceOf(DataException.class)
                .hasMessage("Contract " + PAYMENT_CONTRACT + ":1 is missing required field: status"
                        + " [eventId=" + EVENT_ID + ", lsn=42]")
                .hasMessageNotContainingAny("PAY-9F2C4D7E", "AE000000000000000000001")
                .cause()
                .isInstanceOf(DataException.class)
                .hasMessage("Contract " + PAYMENT_CONTRACT + ":1 is missing required field: status");
        assertThatThrownBy(() -> transform.apply(outboxRecord("PAY-9F2C4D7E", null, 42L, PAYMENT_CONTRACT, payload)))
                .as("a non-UUID id is not echoed")
                .isInstanceOf(DataException.class)
                .hasMessageEndingWith("status [lsn=42]");
        assertThatThrownBy(() -> transform.apply(new SourceRecord(Map.of("server", "opf"), Map.of("lsn", "0/2A"),
                "opf.open_finance.event_outbox", null, Map.of("after", Map.of()))))
                .as("no well-formed context")
                .isInstanceOf(DataException.class)
                .hasMessage("Open Finance ACL requires a schema-based Debezium record");
    }

    /**
     * Drops are counted through Connect's plugin metrics (KIP-877). The only tag the SMT adds is the
     * approved contract, or "unapproved"; ids and LSNs never become labels (HLD 11.5, 21.1).
     */
    @Test
    void shouldCountQuarantinedDropsWithBoundedTags() throws Exception {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,status",
                "quarantine.entries", EVENT_ID + "|42|CHG-1001," + OTHER_EVENT_ID + "|43|CHG-1002"
        ));
        try (Metrics metrics = new Metrics()) {
            Plugin<Transformation<SourceRecord>> plugin = Plugin.wrapInstance(transform, metrics, () -> new LinkedHashMap<>(Map.of(
                    "connector", "open-finance-outbox-postgres", "task", "0", "transformation", "contract")));
            MetricName approved = quarantineMetric("openfinance.payment-submitted:1");
            MetricName unapproved = quarantineMetric("unapproved");
            assertThat(metrics.metric(approved)).as("pre-registered at zero").isNotNull();
            assertThat(metrics.metric(approved).metricValue()).isEqualTo(0.0);

            assertThat(plugin.get().apply(outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT, "{\"paymentId\":\"PAY-1\"}")))
                    .isNull();
            assertThat(plugin.get().apply(outboxRecord(OTHER_EVENT_ID, 43L, 43L, UNKNOWN_CONTRACT, "{}"))).isNull();

            assertThat(metrics.metric(approved).metricValue()).isEqualTo(1.0);
            assertThat(metrics.metric(unapproved).metricValue()).isEqualTo(1.0);
            assertThat(metrics.metrics().keySet().stream().filter(name -> name.group().equals("plugins")))
                    .hasSize(2)
                    .allSatisfy(name -> {
                        assertThat(name.tags()).containsOnlyKeys("connector", "task", "transformation", "contract");
                        assertThat(String.join(",", name.tags().values()))
                                .doesNotContain(EVENT_ID, OTHER_EVENT_ID, "CHG-100", "42", "43");
                    });

            plugin.close();
            assertThat(metrics.metric(approved)).as("removed when the task stops").isNull();
        }
    }

    @Test
    void shouldQuarantineWithoutPluginMetrics() {
        configureQuarantine(EVENT_ID + "|42|CHG-1001");

        assertThat(transform.apply(outboxRecord(EVENT_ID, 42L, 42L, UNKNOWN_CONTRACT, "{}"))).isNull();
    }

    static Stream<Arguments> throwSites() {
        Map<String, Object> contract = Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId",
                "masked.fields", "debtorAccountId");
        Map<String, Object> requiresStatus = Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "required.fields", "paymentId,status");
        String context = " [eventId=" + EVENT_ID + ", lsn=42]";
        Schema afterAsText = SchemaBuilder.struct().field("after", Schema.STRING_SCHEMA).build();

        return Stream.of(
                dataSite("schemaless envelope", contract, new SourceRecord(Map.of("server", "opf"), Map.of("lsn", 42L),
                                "opf.open_finance.event_outbox", null, Map.of("after", Map.of("payload", GUARD_PAYLOAD))),
                        "Open Finance ACL requires a schema-based Debezium record [lsn=42]"),
                dataSite("after column that is not a struct", contract,
                        sourceRecord(afterAsText, new Struct(afterAsText).put("after", GUARD_PAYLOAD)),
                        "Open Finance ACL requires a Debezium after struct [lsn=1]"),
                dataSite("blank contract name", contract, outboxRecord(EVENT_ID, 42L, 42L, " ", GUARD_PAYLOAD),
                        "Required outbox field is missing: contract_name" + context),
                dataSite("unknown contract", contract, outboxRecord(EVENT_ID, 42L, 42L, UNKNOWN_CONTRACT, GUARD_PAYLOAD),
                        "Contract is not allowed: " + UNKNOWN_CONTRACT + ":1" + context),
                dataSite("blank payload", contract, outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT, " "),
                        "Required outbox field is missing: payload" + context),
                dataSite("malformed JSON with an unquoted payload value", contract, outboxRecord(EVENT_ID, 42L, 42L,
                                PAYMENT_CONTRACT, GUARD_PAYLOAD.replace("\"" + GUARD_IBAN + "\"", GUARD_IBAN)),
                        "Open Finance event payload is not valid JSON" + context),
                dataSite("non-object payload", contract, outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT,
                                "[\"" + GUARD_CUSTOMER_ID + "\"," + GUARD_AMOUNT + ",\"" + GUARD_IBAN + "\"]"),
                        "Open Finance event payload must be a JSON object" + context),
                dataSite("missing required field", requiresStatus,
                        outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT, GUARD_PAYLOAD),
                        "Contract " + PAYMENT_CONTRACT + ":1 is missing required field: status" + context),
                dataSite("unserializable sanitized payload", contract, outboxRecord(EVENT_ID, 42L, 42L, PAYMENT_CONTRACT,
                                GUARD_PAYLOAD.replace("{", "{\"fee\":1e999999,")),
                        "Unable to serialize sanitized Open Finance payload" + context),
                dataSite("outbox id holding a payload value", contract,
                        outboxRecord(GUARD_IBAN, 42L, 42L, UNKNOWN_CONTRACT, GUARD_PAYLOAD),
                        "Contract is not allowed: " + UNKNOWN_CONTRACT + ":1 [lsn=42]"),
                configSite("quarantine entry with a payload value as event id", GUARD_IBAN + "|42|CHG-1001"),
                configSite("quarantine entry with a payload value as lsn", EVENT_ID + "|" + GUARD_AMOUNT + "|CHG-1001"),
                configSite("quarantine entry with a payload value in the approval", EVENT_ID + "|42|" + GUARD_CUSTOMER_ID + "@bank")
        );
    }

    /**
     * No exception from any throw site carries a payload value, anywhere in the rendered stack trace
     * that Connect logs and returns in the task status, including causes (HLD 11.5; Principles 7
     * item 6). Each case first proves it reached the intended throw site.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("throwSites")
    void noExceptionMessageContainsPayloadValues(
            String site, ThrowingCallable action, Class<? extends Throwable> type, String expected) {
        Throwable thrown = catchThrowable(action);

        assertThat(thrown).as(site).isInstanceOf(type);
        if (type == DataException.class) {
            assertThat(thrown).as(site).hasMessage(expected);
        } else {
            assertThat(thrown).as(site).hasMessageContaining(expected);
        }
        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        assertThat(trace.toString()).as(site)
                .doesNotContain(GUARD_IBAN, GUARD_CUSTOMER_ID, GUARD_AMOUNT, "123456789012345");
    }

    private static Arguments dataSite(String site, Map<String, Object> config, SourceRecord record, String message) {
        ThrowingCallable action = () -> {
            OpenFinanceContractPiiTransform<SourceRecord> guarded = new OpenFinanceContractPiiTransform<>();
            try {
                guarded.configure(config);
                guarded.apply(record);
            } finally {
                guarded.close();
            }
        };
        return Arguments.of(site, action, DataException.class, message);
    }

    private static Arguments configSite(String site, String quarantineEntries) {
        ThrowingCallable action = () -> new OpenFinanceContractPiiTransform<SourceRecord>().configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "quarantine.entries", quarantineEntries));
        return Arguments.of(site, action, ConfigException.class, "quarantine.entries");
    }

    private void configureQuarantine(String entries) {
        transform.configure(Map.of(
                "allowed.contracts", "openfinance.payment-submitted:1",
                "quarantine.entries", entries
        ));
    }

    private static MetricName quarantineMetric(String contract) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("connector", "open-finance-outbox-postgres");
        tags.put("task", "0");
        tags.put("transformation", "contract");
        tags.put("contract", contract);
        return new MetricName("quarantined-records-total", "plugins", "", tags);
    }

    /** {@code count} distinct valid entries. */
    private static String entries(int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(index -> EVENT_ID + "|" + index + "|CHG-" + (1000 + index))
                .collect(Collectors.joining(","));
    }

    /**
     * A Debezium outbox insert with the event id, the envelope {@code source.lsn} (or no source
     * block when {@code sourceLsn} is null) and the task's source-offset LSN.
     */
    private static SourceRecord outboxRecord(String eventId, Long sourceLsn, long offsetLsn, String contractName,
                                             String payload) {
        Schema afterSchema = SchemaBuilder.struct()
                .name("opf.open_finance.event_outbox.Value")
                .field("id", Schema.STRING_SCHEMA)
                .field("contract_name", Schema.STRING_SCHEMA)
                .field("contract_version", Schema.STRING_SCHEMA)
                .field("payload", Schema.STRING_SCHEMA)
                .build();
        Schema sourceSchema = SchemaBuilder.struct()
                .name("io.debezium.connector.postgresql.Source")
                .optional()
                .field("lsn", Schema.OPTIONAL_INT64_SCHEMA)
                .build();
        Schema envelopeSchema = SchemaBuilder.struct()
                .name("opf.open_finance.event_outbox.Envelope")
                .field("after", afterSchema)
                .field("source", sourceSchema)
                .field("op", Schema.STRING_SCHEMA)
                .build();
        Struct envelope = new Struct(envelopeSchema)
                .put("after", new Struct(afterSchema)
                        .put("id", eventId)
                        .put("contract_name", contractName)
                        .put("contract_version", "1")
                        .put("payload", payload))
                .put("source", sourceLsn == null ? null : new Struct(sourceSchema).put("lsn", sourceLsn))
                .put("op", "c");
        return new SourceRecord(Map.of("server", "opf"), Map.of("lsn", offsetLsn),
                "opf.open_finance.event_outbox", Schema.STRING_SCHEMA, "PAY-1", envelopeSchema, envelope);
    }

    private static SourceRecord record(String contractName, String contractVersion, String payload) {
        Schema afterSchema = SchemaBuilder.struct()
                .name("open_finance.event_outbox.Value")
                .field("contract_name", Schema.STRING_SCHEMA)
                .field("contract_version", Schema.STRING_SCHEMA)
                .field("payload", Schema.STRING_SCHEMA)
                .build();
        Struct after = new Struct(afterSchema)
                .put("contract_name", contractName)
                .put("contract_version", contractVersion)
                .put("payload", payload);

        Schema envelopeSchema = SchemaBuilder.struct()
                .name("open_finance.event_outbox.Envelope")
                .field("after", afterSchema)
                .field("op", Schema.STRING_SCHEMA)
                .build();
        Struct envelope = new Struct(envelopeSchema)
                .put("after", after)
                .put("op", "c");

        return new SourceRecord(
                Map.of("server", "opf"),
                Map.of("lsn", 1L),
                "opf.open_finance.event_outbox",
                Schema.STRING_SCHEMA,
                "PAY-1",
                envelopeSchema,
                envelope
        );
    }

    private static SourceRecord sourceRecord(Schema valueSchema, Object value) {
        return new SourceRecord(
                Map.of("server", "opf"),
                Map.of("lsn", 1L),
                "opf.open_finance.event_outbox",
                Schema.STRING_SCHEMA,
                "PAY-1",
                valueSchema,
                value
        );
    }

    private static String payload(SourceRecord record) {
        Struct envelope = (Struct) record.value();
        Struct after = envelope.getStruct("after");
        return after.getString("payload");
    }
}
