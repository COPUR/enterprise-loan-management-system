package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.header.ConnectHeaders;
import org.apache.kafka.connect.source.SourceRecord;
import org.apache.kafka.connect.transforms.Transformation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenFinancePiiMaskingTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String SALT = "test-only-salt-value-32-bytes-long";
    private static final String CONTRACT = """
            {
              "$schema":"https://json-schema.org/draft/2020-12/schema",
              "type":"object",
              "required":["paymentId","debtor","parties"],
              "additionalProperties":false,
              "properties":{
                "paymentId":{"type":"string","minLength":1},
                "debtor":{
                  "type":"object",
                  "required":["iban"],
                  "additionalProperties":false,
                  "properties":{"iban":{"type":"string"}}
                },
                "parties":{
                  "type":"array",
                  "items":{
                    "type":"object",
                    "required":["iban","nationalIdentityNumber"],
                    "additionalProperties":false,
                    "properties":{
                      "iban":{"type":"string"},
                      "nationalIdentityNumber":{"type":"string"}
                    }
                  }
                }
              }
            }
            """;

    private final OpenFinancePiiMasking<SourceRecord> transform = new OpenFinancePiiMasking<>();

    @AfterEach
    void closeTransform() {
        transform.close();
    }

    @Test
    void shouldRecursivelyMaskAndSaltHashRestrictedPii() throws Exception {
        configure(List.of(
                "RESTRICTED|MASK|**.iban",
                "RESTRICTED|HASH|parties.*.nationalIdentityNumber"
        ));
        String json = """
                {"paymentId":"PAY-1","debtor":{"iban":"AE120001"},
                 "parties":[{"iban":"AE220002","nationalIdentityNumber":"784-1980-1234567-1"}]}
                """;

        SourceRecord first = transform.apply(record(json, "RESTRICTED"));
        SourceRecord second = transform.apply(record(json, "restricted"));
        JsonNode firstPayload = OBJECT_MAPPER.readTree((String) first.value());
        JsonNode secondPayload = OBJECT_MAPPER.readTree((String) second.value());

        assertThat(firstPayload.path("debtor").path("iban").asText()).isEqualTo("[REDACTED]");
        assertThat(firstPayload.path("parties").get(0).path("iban").asText()).isEqualTo("[REDACTED]");
        String hash = firstPayload.path("parties").get(0).path("nationalIdentityNumber").asText();
        assertThat(hash).startsWith("sha256:").hasSize(71);
        assertThat(secondPayload.path("parties").get(0).path("nationalIdentityNumber").asText())
                .isEqualTo(hash);
        assertThat(first).isNotSameAs(record(json, "RESTRICTED"));
    }

    @Test
    void shouldEnforceConsentContractAndSanitizeCustomerReference() throws Exception {
        transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|HASH|**.customerReference,RESTRICTED|MASK|**.revocationReason",
                "contract.schema.resource", "open-finance/schemas/consent-lifecycle-v1.json",
                "hash.salt", SALT
        ));
        String payload = """
                {
                  "eventId":"e3d8c3ba-77ab-4f29-8c39-c606bfe7eb71",
                  "consentId":"CONSENT-1",
                  "customerReference":"CUST-1001",
                  "participantId":"TPP-01",
                  "scopes":["READACCOUNTS"],
                  "status":"REVOKED",
                  "revocationReason":"customer request",
                  "occurredAt":"2026-08-03T03:00:00Z"
                }
                """;

        JsonNode sanitized = OBJECT_MAPPER.readTree(
                (String) transform.apply(record(payload, "RESTRICTED")).value());

        assertThat(sanitized.path("customerReference").asText()).startsWith("sha256:");
        assertThat(sanitized.path("revocationReason").asText()).isEqualTo("[REDACTED]");
    }

    @Test
    void shouldSelectPolicyByClassificationHeader() throws Exception {
        configure(List.of(
                "CONFIDENTIAL|MASK|**.iban",
                "RESTRICTED|HASH|**.iban",
                "RESTRICTED|MASK|**.nationalIdentityNumber"
        ));
        String json = validJson();

        JsonNode confidential = OBJECT_MAPPER.readTree(
                (String) transform.apply(record(json, "CONFIDENTIAL")).value());
        JsonNode restricted = OBJECT_MAPPER.readTree(
                (String) transform.apply(record(json, "RESTRICTED")).value());

        assertThat(confidential.path("debtor").path("iban").asText()).isEqualTo("[REDACTED]");
        assertThat(confidential.path("parties").get(0).path("nationalIdentityNumber").asText())
                .isEqualTo("784-1980-1234567-1");
        assertThat(restricted.path("debtor").path("iban").asText()).startsWith("sha256:");
    }

    @Test
    void shouldFailClosedForMissingMetadataMalformedJsonAndContractViolations() {
        configure(List.of("RESTRICTED|MASK|**.iban"));

        assertThatThrownBy(() -> transform.apply(record(validJson(), null)))
                .isInstanceOf(DataException.class)
                .hasMessage("Required data-classification header is missing");
        assertThatThrownBy(() -> transform.apply(record(validJson(), "PUBLIC")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("not approved");
        assertThatThrownBy(() -> transform.apply(record("{not-json", "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessage("Open Finance payload is not valid JSON")
                .hasMessageNotContaining("not-json");
        assertThatThrownBy(() -> transform.apply(record("[]", "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("JSON object");
        assertThatThrownBy(() -> transform.apply(record(
                "{\"paymentId\":\"PAY-1\",\"debtor\":{},\"parties\":[]}", "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("schema contract violation")
                .hasMessageNotContaining("PAY-1");
    }

    @Test
    void shouldRejectNonTextPiiAndConflictingPolicies() {
        configure(
                CONTRACT.replace("{\"type\":\"string\"}", "{\"type\":[\"string\",\"number\"]}"),
                List.of("RESTRICTED|MASK|**.iban")
        );
        String numericIban = validJson().replace("\"AE120001\"", "1234");
        assertThatThrownBy(() -> transform.apply(record(numericIban, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("textual value");

        configure(CONTRACT, List.of(
                "RESTRICTED|MASK|**.iban",
                "RESTRICTED|HASH|debtor.iban"
        ));
        assertThatThrownBy(() -> transform.apply(record(validJson(), "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("Conflicting PII policy");
    }

    @Test
    void shouldCopySchemalessMapsWithoutMutatingInput() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        Map<String, Object> debtor = new LinkedHashMap<>();
        debtor.put("iban", "AE120001");
        Map<String, Object> party = Map.of(
                "iban", "AE220002",
                "nationalIdentityNumber", "784-1980-1234567-1"
        );
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("paymentId", "PAY-1");
        input.put("debtor", debtor);
        input.put("parties", List.of(party));

        SourceRecord result = transform.apply(record(input, null, "RESTRICTED"));

        assertThat(debtor.get("iban")).isEqualTo("AE120001");
        assertThat(result.value()).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) ((Map<?, ?>) result.value()).get("debtor")).get("iban"))
                .isEqualTo("[REDACTED]");
    }

    @Test
    void shouldPreserveStructAndByteArrayRepresentations() throws Exception {
        String simpleSchema = """
                {"type":"object","required":["iban"],"additionalProperties":false,
                 "properties":{"iban":{"type":"string"}}}
                """;
        configure(simpleSchema, List.of("RESTRICTED|MASK|iban"));
        Schema schema = SchemaBuilder.struct().field("iban", Schema.STRING_SCHEMA).build();
        Struct input = new Struct(schema).put("iban", "AE120001");

        SourceRecord structResult = transform.apply(record(input, schema, "RESTRICTED"));
        assertThat(((Struct) structResult.value()).getString("iban")).isEqualTo("[REDACTED]");
        assertThat(input.getString("iban")).isEqualTo("AE120001");

        byte[] bytes = "{\"iban\":\"AE120001\"}".getBytes(StandardCharsets.UTF_8);
        SourceRecord byteResult = transform.apply(record(bytes, Schema.BYTES_SCHEMA, "RESTRICTED"));
        assertThat(OBJECT_MAPPER.readTree((byte[]) byteResult.value()).path("iban").asText())
                .isEqualTo("[REDACTED]");
    }

    @Test
    void shouldRoundTripAllConnectJsonTypesWithoutMutation() {
        transform.configure(Map.of(
                "allowed.classifications", "CONFIDENTIAL",
                "policy.rules", List.of(),
                "contract.schema", "{\"type\":\"object\"}"
        ));
        Schema nestedSchema = SchemaBuilder.struct()
                .field("name", Schema.STRING_SCHEMA)
                .build();
        Schema schema = SchemaBuilder.struct()
                .field("nested", nestedSchema)
                .field("strings", SchemaBuilder.array(Schema.STRING_SCHEMA).build())
                .field("scores", SchemaBuilder.map(Schema.STRING_SCHEMA, Schema.INT32_SCHEMA).build())
                .field("flag", Schema.BOOLEAN_SCHEMA)
                .field("int8", Schema.INT8_SCHEMA)
                .field("int16", Schema.INT16_SCHEMA)
                .field("int32", Schema.INT32_SCHEMA)
                .field("int64", Schema.INT64_SCHEMA)
                .field("float32", Schema.FLOAT32_SCHEMA)
                .field("float64", Schema.FLOAT64_SCHEMA)
                .field("bytes", Schema.BYTES_SCHEMA)
                .field("optional", Schema.OPTIONAL_STRING_SCHEMA)
                .build();
        Struct input = new Struct(schema)
                .put("nested", new Struct(nestedSchema).put("name", "value"))
                .put("strings", List.of("one", "two"))
                .put("scores", Map.of("risk", 7))
                .put("flag", true)
                .put("int8", (byte) 8)
                .put("int16", (short) 16)
                .put("int32", 32)
                .put("int64", 64L)
                .put("float32", 3.2F)
                .put("float64", 6.4D)
                .put("bytes", new byte[]{1, 2, 3})
                .put("optional", null);

        Struct output = (Struct) transform.apply(record(input, schema, "CONFIDENTIAL")).value();

        assertThat(output).isNotSameAs(input);
        assertThat(output.getStruct("nested").getString("name")).isEqualTo("value");
        assertThat(output.getArray("strings")).containsExactly("one", "two");
        assertThat(output.getMap("scores")).containsEntry("risk", 7);
        assertThat(output.getBoolean("flag")).isTrue();
        assertThat(output.getInt8("int8")).isEqualTo((byte) 8);
        assertThat(output.getInt16("int16")).isEqualTo((short) 16);
        assertThat(output.getInt32("int32")).isEqualTo(32);
        assertThat(output.getInt64("int64")).isEqualTo(64L);
        assertThat(output.getFloat32("float32")).isEqualTo(3.2F);
        assertThat(output.getFloat64("float64")).isEqualTo(6.4D);
        assertThat(output.getBytes("bytes")).containsExactly(1, 2, 3);
        assertThat(output.get("optional")).isNull();
    }

    @Test
    void shouldSupportJsonNodesAndRejectUnsupportedRepresentations() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        JsonNode input;
        try {
            input = OBJECT_MAPPER.readTree(validJson());
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
        SourceRecord result = transform.apply(record(input, null, "RESTRICTED"));
        assertThat(((JsonNode) result.value()).path("debtor").path("iban").asText())
                .isEqualTo("[REDACTED]");
        assertThat(input.path("debtor").path("iban").asText()).isEqualTo("AE120001");

        assertThatThrownBy(() -> transform.apply(record(42, null, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("Unsupported");
        assertThatThrownBy(() -> transform.apply(record(new byte[]{0, 1, 2}, Schema.BYTES_SCHEMA, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessage("Open Finance payload is not valid JSON");
    }

    @Test
    void shouldRejectInvalidHeaderTypesAndPostMaskContractDrift() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        ConnectHeaders numericHeaders = new ConnectHeaders();
        numericHeaders.addInt("dataClassification", 7);
        SourceRecord numericHeader = sourceRecord(validJson(), Schema.STRING_SCHEMA, numericHeaders);
        assertThatThrownBy(() -> transform.apply(numericHeader))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("header is missing");

        ConnectHeaders blankHeaders = new ConnectHeaders();
        blankHeaders.addString("dataClassification", " ");
        assertThatThrownBy(() -> transform.apply(sourceRecord(
                validJson(), Schema.STRING_SCHEMA, blankHeaders)))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("header is missing");

        String rawIbanOnly = """
                {"type":"object","required":["iban"],"additionalProperties":false,
                 "properties":{"iban":{"type":"string","pattern":"^AE[0-9]+$"}}}
                """;
        configure(rawIbanOnly, List.of("RESTRICTED|MASK|iban"));
        assertThatThrownBy(() -> transform.apply(record("{\"iban\":\"AE120001\"}", "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("schema contract violation");
    }

    @Test
    void shouldPassTombstonesAndRejectUseAfterClose() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        SourceRecord tombstone = record(null, null, "RESTRICTED");
        assertThat(transform.apply(tombstone)).isSameAs(tombstone);

        transform.close();
        assertThatThrownBy(() -> transform.apply(record(validJson(), "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("not configured");
    }

    @Test
    void shouldClearSupersededSaltWithoutChangingTheActiveHashPolicy() throws Exception {
        configure(List.of("RESTRICTED|HASH|**.iban"));
        String firstHash = OBJECT_MAPPER.readTree(
                (String) transform.apply(record(validJson(), "RESTRICTED")).value())
                .path("debtor").path("iban").asText();

        transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|HASH|**.iban",
                "contract.schema", CONTRACT,
                "hash.salt", "replacement-test-salt-value-32-bytes"
        ));
        String replacementHash = OBJECT_MAPPER.readTree(
                (String) transform.apply(record(validJson(), "RESTRICTED")).value())
                .path("debtor").path("iban").asText();

        assertThat(replacementHash).startsWith("sha256:").isNotEqualTo(firstHash);
    }

    @Test
    void shouldRejectUnsafePolicyConfiguration() {
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "bad-rule",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class);
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "PUBLIC|MASK|**.iban",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class);
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|REMOVE|**.iban",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class);
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|HASH|**.iban",
                "contract.schema", CONTRACT,
                "hash.salt", "short"
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("16 UTF-8 bytes");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|bad..path",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class);
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban"
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("Exactly one");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", " ",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("at least one");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "classification.header", " ",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("must not be blank");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "mask.replacement", " ",
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("must not be blank");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "contract.schema", CONTRACT,
                "contract.schema.resource", "open-finance/schemas/payment-submitted-v1.json"
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("Exactly one");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "contract.schema.resource", "missing-schema.json"
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("not found");
        assertThatThrownBy(() -> transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK| " ,
                "contract.schema", CONTRACT
        ))).isInstanceOf(ConfigException.class).hasMessageContaining("path must not be blank");
    }

    @Test
    void shouldLoadClasspathSchemaAndExposePluginMetadata() {
        transform.configure(Map.of(
                "allowed.classifications", "CONFIDENTIAL",
                "policy.rules", "CONFIDENTIAL|MASK|**.debtorAccountReference",
                "contract.schema.resource", "open-finance/schemas/payment-submitted-v1.json"
        ));

        assertThat(transform.config().names()).contains(
                "classification.header", "policy.rules", "contract.schema.resource", "hash.salt");
        assertThat(ServiceLoader.load(Transformation.class).stream()
                .map(provider -> provider.type().getName()))
                .contains(OpenFinancePiiMasking.class.getName());

        String invalidTimestamp = """
                {"paymentId":"PAY-1","consentId":"CONSENT-1","status":"ACCEPTED",
                 "amount":100,"currency":"AED","debtorAccountReference":"[REDACTED]",
                 "creditorAccountReference":"[REDACTED]","occurredAt":"not-a-timestamp"}
                """;
        assertThatThrownBy(() -> transform.apply(record(invalidTimestamp, "CONFIDENTIAL")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("schema contract violation")
                .hasMessageContaining("format");
    }

    private void configure(List<String> rules) {
        configure(CONTRACT, rules);
    }

    private void configure(String contract, List<String> rules) {
        transform.configure(Map.of(
                "allowed.classifications", "CONFIDENTIAL,RESTRICTED",
                "policy.rules", rules,
                "contract.schema", contract,
                "hash.salt", SALT
        ));
    }

    private static String validJson() {
        return """
                {"paymentId":"PAY-1","debtor":{"iban":"AE120001"},
                 "parties":[{"iban":"AE220002","nationalIdentityNumber":"784-1980-1234567-1"}]}
                """;
    }

    private static SourceRecord record(Object value, String classification) {
        Schema schema = value instanceof String ? Schema.STRING_SCHEMA : null;
        return record(value, schema, classification);
    }

    private static SourceRecord record(Object value, Schema valueSchema, String classification) {
        ConnectHeaders headers = new ConnectHeaders();
        if (classification != null) {
            headers.addString("dataClassification", classification);
        }
        return sourceRecord(value, valueSchema, headers);
    }

    private static SourceRecord sourceRecord(Object value, Schema valueSchema, ConnectHeaders headers) {
        return new SourceRecord(
                Map.of("server", "opf"),
                Map.of("lsn", 1L),
                "openfinance.provider.payment.v1",
                0,
                Schema.STRING_SCHEMA,
                "PAY-1",
                valueSchema,
                value,
                1L,
                headers
        );
    }
}
