package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenFinanceContractPiiTransformTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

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
