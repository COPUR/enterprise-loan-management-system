package com.enterprise.openfinance.connect;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.connect.data.Date;
import org.apache.kafka.connect.data.Decimal;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.data.Time;
import org.apache.kafka.connect.data.Timestamp;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.header.ConnectHeaders;
import org.apache.kafka.connect.json.JsonConverter;
import org.apache.kafka.connect.sink.SinkRecord;
import org.apache.kafka.connect.source.SourceRecord;
import org.apache.kafka.connect.transforms.Transformation;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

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

    private static final String PAYMENT_SCHEMA = "open-finance/schemas/payment-submitted-v1.json";
    private static final String PRIVACY_PREFIX = "transforms.privacy.";
    private static final String DEBTOR_IBAN = "AE000000000000000000001";
    private static final String CREDITOR_IBAN = "AE000000000000000000002";
    private static final String EVENT_ID = "3f1c2b7a-8d4e-4f6a-9b2c-1e5d7a9c3b40";
    private static final long TIMESTAMP_MILLIS = 1_785_726_000_123L;
    private static final int EPOCH_DAY = 20_669;
    private static final int MILLIS_OF_DAY = 10_800_123;
    // Distinctive values that must never reach an exception message or stack trace (HLD 11.3, 11.5).
    private static final String GUARD_SALT = "guard-salt-7f3e9c1d-never-logged";
    private static final String GUARD_SHORT_SALT = "short-7f3e9c1d";
    private static final String GUARD_IBAN = "AE070331234567890123456";
    private static final String GUARD_CUSTOMER_ID = "CUST-7781-GUARD";
    private static final String GUARD_AMOUNT = "123456789012345.6789";
    private static final String GUARD_PAYLOAD = "{\"customerId\":\"" + GUARD_CUSTOMER_ID + "\",\"amount\":" + GUARD_AMOUNT
            + ",\"debtor\":{\"iban\":\"" + GUARD_IBAN + "\"}}";
    private static final String OPEN_CONTRACT = "{\"type\":\"object\"}";
    private static final long GUARD_LSN = 24_023_128L;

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
                .hasMessageStartingWith("Required data-classification header is missing");
        assertThatThrownBy(() -> transform.apply(record(validJson(), "PUBLIC")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("not approved");
        assertThatThrownBy(() -> transform.apply(record("{not-json", "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("Open Finance payload is not valid JSON")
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
                .hasMessageStartingWith("Open Finance payload is not valid JSON");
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

    @Test
    void shouldPreserveExactDecimalAmountForStringPayloads() {
        configurePaymentContract();

        for (String amount : List.of("123456789012345.6789", "100.10")) {
            String output = (String) transform.apply(record(paymentWireValue(amount), "CONFIDENTIAL")).value();

            assertThat(output).as(amount).contains("\"amount\":" + amount + ",");
        }
    }

    @Test
    void shouldEnforceExclusiveMinimumOnExactDecimals() {
        configurePaymentContract();

        assertThatCode(() -> transform.apply(record(paymentWireValue("0.0001"), "CONFIDENTIAL")))
                .doesNotThrowAnyException();
        for (String amount : List.of("0", "0.00", "-0.01")) {
            assertThatThrownBy(() -> transform.apply(record(paymentWireValue(amount), "CONFIDENTIAL")))
                    .as(amount)
                    .isInstanceOf(DataException.class)
                    .hasMessageContaining("schema contract violation")
                    .hasMessageContaining("exclusiveMinimum");
        }
    }

    /** PostgreSQL keeps microseconds and java.time writes up to nanoseconds; both are RFC 3339 date-times. */
    @Test
    void shouldAcceptRfc3339FractionalSecondsUpToNanoseconds() {
        configurePaymentContract();

        for (String occurredAt : List.of("2026-08-03T03:00:00.123456Z", "2026-08-03T03:00:00.123456789Z")) {
            String value = paymentWireValue("100.10").replace("2026-08-03T03:00:00.123456Z", occurredAt);

            String output = (String) transform.apply(record(value, "CONFIDENTIAL")).value();

            assertThat(output).as(occurredAt).contains("\"occurredAt\":\"" + occurredAt + "\"");
        }
    }

    /**
     * RESTRICTED payments are protected at least as strongly as CONFIDENTIAL ones (HLD 3 principle 4,
     * 11.3). The inline contract drops the canonical const, so only the committed MASK rules can
     * redact the raw references.
     */
    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void shouldMaskRawAccountReferencesForRestrictedPayments(Definition definition) throws Exception {
        Map<String, Object> privacy = committedPrivacyConfig(definition);
        privacy.remove("contract.schema.resource");
        privacy.put("contract.schema", paymentContractWithoutConst());
        transform.configure(privacy);
        String raw = paymentWireValue("100.10")
                .replace("\"debtorAccountReference\":\"[REDACTED]\"", "\"debtorAccountReference\":\"" + DEBTOR_IBAN + "\"")
                .replace("\"creditorAccountReference\":\"[REDACTED]\"", "\"creditorAccountReference\":\"" + CREDITOR_IBAN + "\"");

        String output = (String) transform.apply(record(raw, "RESTRICTED")).value();

        JsonNode published = OBJECT_MAPPER.readTree(output);
        assertThat(published.path("debtorAccountReference").asText()).isEqualTo("[REDACTED]");
        assertThat(published.path("creditorAccountReference").asText()).isEqualTo("[REDACTED]");
        assertThat(output).doesNotContain(DEBTOR_IBAN, CREDITOR_IBAN);
    }

    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void shouldKeepMaskedReferencesForRestrictedPayment(Definition definition) {
        transform.configure(committedPrivacyConfig(definition));
        String masked = paymentWireValue("100.10");

        String output = (String) transform.apply(record(masked, "RESTRICTED")).value();

        assertThat(output).isEqualTo(masked);
    }

    @Test
    void shouldPreserveConnectLogicalTypesInStructPayloads() {
        transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "contract.schema", "{\"type\":\"object\"}"
        ));
        Struct input = logicalTypesStruct();

        Struct output = (Struct) transform.apply(record(input, input.schema(), "RESTRICTED")).value();

        assertThat(output.get("amount")).isInstanceOf(BigDecimal.class);
        assertThat(output.get("amount").equals(new BigDecimal("100.10")))
                .as("scale-sensitive BigDecimal.equals, was %s", output.get("amount"))
                .isTrue();
        assertThat(output.get("optionalAmount")).isNull();
        assertThat(output.get("occurredAt")).isEqualTo(new java.util.Date(TIMESTAMP_MILLIS));
        assertThat(output.get("executionDate")).isEqualTo(new java.util.Date(EPOCH_DAY * 86_400_000L));
        assertThat(output.get("cutOffTime")).isEqualTo(new java.util.Date(MILLIS_OF_DAY));
        assertThat(output.getStruct("debtor").getString("iban")).isEqualTo("[REDACTED]");
        assertThat(output.getArray("parties"))
                .extracting(party -> ((Struct) party).getString("iban"))
                .containsExactly("[REDACTED]", "[REDACTED]");
        assertThat(output.getArray("parties"))
                .extracting(party -> ((Struct) party).getString("role"))
                .containsExactly("creditor", "ultimateCreditor");
        assertThat(input.getStruct("debtor").getString("iban")).isEqualTo("AE000000000000000000001");
        assertThat(((Struct) input.getArray("parties").get(0)).getString("iban"))
                .isEqualTo("AE000000000000000000002");
    }

    @Test
    void shouldValidateStructLogicalTypesUsingJsonConverterRepresentation() {
        transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban",
                "contract.schema", """
                        {"type":"object","required":["amount","occurredAt","executionDate","cutOffTime"],
                         "properties":{
                           "amount":{"type":"number","exclusiveMinimum":100.09,"maximum":100.1},
                           "optionalAmount":{"type":"null"},
                           "occurredAt":{"type":"integer","const":%d},
                           "executionDate":{"type":"integer","const":%d},
                           "cutOffTime":{"type":"integer","const":%d}}}
                        """.formatted(TIMESTAMP_MILLIS, EPOCH_DAY, MILLIS_OF_DAY)
        ));
        Struct input = logicalTypesStruct();

        Struct output = (Struct) transform.apply(record(input, input.schema(), "RESTRICTED")).value();

        assertThat(output.get("amount")).isEqualTo(new BigDecimal("100.10"));
        assertThat(output.get("occurredAt")).isEqualTo(new java.util.Date(TIMESTAMP_MILLIS));
    }

    @Test
    void shouldFailClosedWhenStructTimestampMeetsDateTimeStringContract() {
        transform.configure(Map.of(
                "allowed.classifications", "RESTRICTED",
                "policy.rules", List.of(),
                "contract.schema", """
                        {"type":"object","properties":{"occurredAt":{"type":"string","format":"date-time"}}}
                        """
        ));
        Schema schema = SchemaBuilder.struct().field("occurredAt", Timestamp.SCHEMA).build();
        Struct input = new Struct(schema).put("occurredAt", new java.util.Date(TIMESTAMP_MILLIS));

        assertThatThrownBy(() -> transform.apply(record(input, schema, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageContaining("schema contract violation");
    }

    @Test
    void shouldPreserveSchemalessLeafTypes() {
        configure("{\"type\":\"object\"}", List.of("RESTRICTED|MASK|**.iban"));
        Map<String, Object> debtor = new LinkedHashMap<>();
        debtor.put("iban", "AE000000000000000000001");
        debtor.put("weight", 0.25D);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("amount", new BigDecimal("100.10"));
        input.put("rate", 1.5D);
        input.put("count", 7L);
        input.put("flag", true);
        input.put("missing", null);
        input.put("tags", List.of("urgent", 3L, new BigDecimal("0.0001")));
        input.put("debtor", debtor);
        input.put("parties", List.of(Map.of("iban", "AE000000000000000000002", "share", new BigDecimal("1.50"))));

        @SuppressWarnings("unchecked")
        Map<String, Object> output = (Map<String, Object>) transform.apply(record(input, null, "RESTRICTED")).value();

        assertThat(output.get("amount")).isInstanceOf(BigDecimal.class);
        assertThat(output.get("amount").equals(new BigDecimal("100.10"))).isTrue();
        assertThat(output.get("rate")).isInstanceOf(Double.class).isEqualTo(1.5D);
        assertThat(output.get("count")).isInstanceOf(Long.class).isEqualTo(7L);
        assertThat(output.get("flag")).isEqualTo(Boolean.TRUE);
        assertThat(output).containsEntry("missing", null);
        assertThat(output.get("tags")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly("urgent", 3L, new BigDecimal("0.0001"));
        assertThat(((List<?>) output.get("tags")).get(1)).isInstanceOf(Long.class);
        Map<?, ?> maskedDebtor = (Map<?, ?>) output.get("debtor");
        assertThat(maskedDebtor.get("iban")).isEqualTo("[REDACTED]");
        assertThat(maskedDebtor.get("weight")).isInstanceOf(Double.class).isEqualTo(0.25D);
        Map<?, ?> party = (Map<?, ?>) ((List<?>) output.get("parties")).get(0);
        assertThat(party.get("iban")).isEqualTo("[REDACTED]");
        assertThat(party.get("share").equals(new BigDecimal("1.50"))).isTrue();
        assertThat(debtor.get("iban")).isEqualTo("AE000000000000000000001");
    }

    @Test
    void schemalessMapWithFloatLeafStaysJsonConverterSerializable() {
        configure("{\"type\":\"object\"}", List.of("RESTRICTED|MASK|**.iban"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("amount", 1.5D);
        input.put("debtor", Map.of("iban", "AE000000000000000000001"));

        Object output = transform.apply(record(input, null, "RESTRICTED")).value();

        assertThat(((Map<?, ?>) output).get("amount")).isEqualTo(Double.valueOf(1.5));
        try (JsonConverter converter = new JsonConverter()) {
            converter.configure(Map.of("schemas.enable", "false"), false);
            byte[] serialized = converter.fromConnectData("openfinance.provider.payment.v1", null, output);
            assertThat(new String(serialized, StandardCharsets.UTF_8))
                    .isEqualTo("{\"amount\":1.5,\"debtor\":{\"iban\":\"[REDACTED]\"}}");
        }
    }

    @Test
    void shouldProjectConnectMapsAndBuffersAndRejectNonStringMapKeys() {
        configure("{\"type\":\"object\"}", List.of("RESTRICTED|MASK|**.iban"));
        Schema accountSchema = SchemaBuilder.struct().field("iban", Schema.STRING_SCHEMA).build();
        Schema schema = SchemaBuilder.struct()
                .field("accounts", SchemaBuilder.map(Schema.STRING_SCHEMA, accountSchema).build())
                .field("limits", SchemaBuilder.map(Schema.STRING_SCHEMA, Decimal.schema(2)).build())
                .field("signature", Schema.BYTES_SCHEMA)
                .build();
        java.nio.ByteBuffer signature = java.nio.ByteBuffer.wrap(new byte[]{7, 8, 9});
        Struct input = new Struct(schema)
                .put("accounts", Map.of("primary", new Struct(accountSchema).put("iban", "AE000000000000000000001")))
                .put("limits", Map.of("daily", new BigDecimal("5000.00")))
                .put("signature", signature);

        Struct output = (Struct) transform.apply(record(input, schema, "RESTRICTED")).value();

        assertThat(((Struct) output.getMap("accounts").get("primary")).getString("iban")).isEqualTo("[REDACTED]");
        assertThat(output.getMap("limits").get("daily").equals(new BigDecimal("5000.00"))).isTrue();
        assertThat(output.get("signature")).isSameAs(signature);
        assertThat(signature.remaining()).isEqualTo(3);

        Schema intKeyed = SchemaBuilder.struct()
                .field("byId", SchemaBuilder.map(Schema.INT32_SCHEMA, Schema.STRING_SCHEMA).build())
                .build();
        Struct intKeyedInput = new Struct(intKeyed).put("byId", Map.of(1, "AE000000000000000000001"));
        assertThatThrownBy(() -> transform.apply(record(intKeyedInput, intKeyed, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("JSON object keys must be strings");
    }

    @Test
    void shouldFailClosedWhenSanitizedTreeNoLongerMatchesTheSourceShape() {
        assertThatThrownBy(() -> OpenFinancePiiMasking.overlay(
                List.of("a", "b"), OBJECT_MAPPER.createArrayNode().add("a")))
                .isInstanceOf(DataException.class)
                .hasMessage("Sanitized value no longer matches the source shape at $");
        assertThatThrownBy(() -> OpenFinancePiiMasking.overlay(
                Map.of("iban", "AE000000000000000000001"), OBJECT_MAPPER.createObjectNode().put("iban", 1)))
                .isInstanceOf(DataException.class)
                .hasMessage("Sanitized value no longer matches the source shape at iban")
                .hasMessageNotContaining("AE000000000000000000001");
        assertThatThrownBy(() -> OpenFinancePiiMasking.overlay(
                Map.of("debtor", Map.of("iban", "AE000000000000000000001")),
                OBJECT_MAPPER.createObjectNode().put("debtor", "[REDACTED]")))
                .isInstanceOf(DataException.class)
                .hasMessage("Sanitized value no longer matches the source shape at debtor");
        assertThatThrownBy(() -> OpenFinancePiiMasking.overlay(
                Map.of("amount", new BigDecimal("1.00")), OBJECT_MAPPER.createObjectNode()))
                .isInstanceOf(DataException.class)
                .hasMessage("Sanitized value no longer matches the source shape at amount");
        assertThatThrownBy(() -> OpenFinancePiiMasking.overlay(
                Map.of(1, "AE000000000000000000001"), OBJECT_MAPPER.createObjectNode()))
                .isInstanceOf(DataException.class)
                .hasMessage("JSON object keys must be strings");
    }

    @Test
    void shouldFailClosedWhenSchemalessLeafCannotCarryItsSanitizedProjection() {
        configure("{\"type\":\"object\"}", List.of("RESTRICTED|MASK|**.iban"));
        Map<String, Object> setOfParties = new LinkedHashMap<>();
        setOfParties.put("parties", java.util.Set.of(Map.of("iban", "AE000000000000000000001")));
        Map<String, Object> uuidIban = new LinkedHashMap<>();
        uuidIban.put("debtor", Map.of("iban", java.util.UUID.fromString("5b0c9a3e-2f6d-4c1a-9e7b-3d8f1a2b4c6e")));

        assertThatThrownBy(() -> transform.apply(record(setOfParties, null, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("Sanitized value no longer matches the source shape at parties")
                .hasMessageNotContaining("AE000000000000000000001");
        assertThatThrownBy(() -> transform.apply(record(uuidIban, null, "RESTRICTED")))
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("Sanitized value no longer matches the source shape at debtor.iban")
                .hasMessageNotContaining("5b0c9a3e");
    }

    /**
     * Violations carry the EventRouter {@code id} header and the source-offset LSN for triage, never
     * payload values (HLD 11.5).
     */
    @Test
    void shouldIncludeEventIdHeaderAndLsnInViolationContext() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        ConnectHeaders headers = new ConnectHeaders();
        headers.addString("id", EVENT_ID.toUpperCase(java.util.Locale.ROOT));
        headers.addString("dataClassification", "RESTRICTED");
        SourceRecord invalid = new SourceRecord(Map.of("server", "opf"), Map.of("lsn", 24_023_128L),
                "openfinance.provider.payment.v1", 0, Schema.STRING_SCHEMA, "PAY-1", Schema.STRING_SCHEMA,
                "{\"paymentId\":\"PAY-1\",\"debtor\":{},\"parties\":[]}", 1L, headers);

        assertThatThrownBy(() -> transform.apply(invalid))
                .isInstanceOf(DataException.class)
                .hasMessageStartingWith("Open Finance schema contract violation at ")
                .hasMessageEndingWith(" [eventId=" + EVENT_ID + ", lsn=24023128]")
                .hasMessageNotContaining("PAY-1")
                .cause()
                .isInstanceOf(DataException.class)
                .hasMessageNotContaining("lsn=");
    }

    @Test
    void shouldNotEchoNonUuidHeaderValuesInViolationContext() {
        configure(List.of("RESTRICTED|MASK|**.iban"));
        ConnectHeaders ibanId = new ConnectHeaders();
        ibanId.addString("id", "AE120001000000123456789");
        ConnectHeaders numericId = new ConnectHeaders();
        numericId.addLong("id", 42L);

        assertThatThrownBy(() -> transform.apply(sourceRecord(validJson(), Schema.STRING_SCHEMA, ibanId)))
                .isInstanceOf(DataException.class)
                .hasMessage("Required data-classification header is missing [lsn=1]");
        assertThatThrownBy(() -> transform.apply(sourceRecord(validJson(), Schema.STRING_SCHEMA, numericId)))
                .isInstanceOf(DataException.class)
                .hasMessage("Required data-classification header is missing [lsn=1]");
        SourceRecord textualLsn = new SourceRecord(Map.of("server", "opf"), Map.of("lsn", "0/16B3748"),
                "openfinance.provider.payment.v1", 0, Schema.STRING_SCHEMA, "PAY-1", Schema.STRING_SCHEMA,
                validJson(), 1L, ibanId);
        assertThatThrownBy(() -> transform.apply(textualLsn))
                .isInstanceOf(DataException.class)
                .hasMessage("Required data-classification header is missing");
        OpenFinancePiiMasking<SinkRecord> sinkTransform = new OpenFinancePiiMasking<>();
        sinkTransform.configure(Map.of("allowed.classifications", "RESTRICTED",
                "policy.rules", "RESTRICTED|MASK|**.iban", "contract.schema", CONTRACT));
        assertThatThrownBy(() -> sinkTransform.apply(new SinkRecord("openfinance.provider.payment.v1", 0,
                Schema.STRING_SCHEMA, "PAY-1", Schema.STRING_SCHEMA, validJson(), 42L)))
                .isInstanceOf(DataException.class)
                .hasMessage("Required data-classification header is missing");
        sinkTransform.close();
    }

    static Stream<Arguments> throwSites() {
        String guardContract = """
                {"type":"object","additionalProperties":false,
                 "properties":{
                   "customerId":{"type":"string","maxLength":20},
                   "amount":{"type":"number","maximum":1000},
                   "debtor":{"type":"object","additionalProperties":false,
                             "properties":{"iban":{"type":"string","pattern":"^AE[0-9]+$"}}}}}
                """;
        Map<String, Object> hashing = guardConfig(OPEN_CONTRACT, "RESTRICTED|HASH|**.customerId", "RESTRICTED|MASK|**.iban");
        Map<String, Object> ibanPattern = guardConfig(guardContract.replace("\"maximum\":1000", "\"maximum\":1e20"),
                "RESTRICTED|MASK|**.iban");
        Map<String, Object> hashedTooLong = guardConfig(guardContract.replace("\"maximum\":1000", "\"maximum\":1e20")
                .replace("\"pattern\":\"^AE[0-9]+$\"", "\"minLength\":1"), "RESTRICTED|HASH|**.customerId");
        Map<String, Object> hashedAmount = guardConfig(OPEN_CONTRACT, "RESTRICTED|HASH|amount");
        Map<String, Object> conflicting = guardConfig(OPEN_CONTRACT, "RESTRICTED|MASK|**.iban", "RESTRICTED|HASH|debtor.iban");
        String context = " [eventId=" + EVENT_ID + ", lsn=" + GUARD_LSN + "]";

        Map<String, Object> shapeDrift = new LinkedHashMap<>();
        shapeDrift.put("customerId", GUARD_CUSTOMER_ID);
        shapeDrift.put("debtor", Map.of("iban", new StringBuilder(GUARD_IBAN)));
        Map<Object, Object> integerKey = new LinkedHashMap<>();
        integerKey.put(7, GUARD_IBAN);

        return Stream.of(
                dataSite("missing classification", hashing, guardRecord(GUARD_PAYLOAD, null, EVENT_ID),
                        "Required data-classification header is missing" + context),
                dataSite("unapproved classification", hashing, guardRecord(GUARD_PAYLOAD, "PUBLIC", EVENT_ID),
                        "Data classification is not approved: PUBLIC" + context),
                dataSite("malformed JSON text", hashing,
                        guardRecord(GUARD_PAYLOAD.replace("\"" + GUARD_IBAN + "\"", GUARD_IBAN), "RESTRICTED", EVENT_ID),
                        "Open Finance payload is not valid JSON" + context),
                dataSite("malformed JSON bytes", hashing, guardRecord(GUARD_PAYLOAD.replace("\"" + GUARD_IBAN + "\"",
                        GUARD_IBAN).getBytes(StandardCharsets.UTF_8), "RESTRICTED", EVENT_ID),
                        "Open Finance payload is not valid JSON" + context),
                dataSite("non-object payload", hashing, guardRecord(
                        "[\"" + GUARD_CUSTOMER_ID + "\"," + GUARD_AMOUNT + ",\"" + GUARD_IBAN + "\"]", "RESTRICTED", EVENT_ID),
                        "Open Finance payload must be a JSON object" + context),
                dataSite("unsupported representation", hashing,
                        guardRecord(java.util.Set.of(GUARD_IBAN, GUARD_CUSTOMER_ID), "RESTRICTED", EVENT_ID),
                        "Unsupported Open Finance JSON payload representation" + context),
                dataSite("pre-validation violation of a payload value", guardConfig(guardContract, "RESTRICTED|MASK|**.iban"),
                        guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "Open Finance schema contract violation at /amount (keyword=maximum)" + context),
                dataSite("pre-validation violation of a property named by a payload value",
                        guardConfig(guardContract, "RESTRICTED|MASK|**.iban"),
                        guardRecord("{\"" + GUARD_IBAN + "\":\"" + GUARD_CUSTOMER_ID + "\"}", "RESTRICTED", EVENT_ID),
                        "Open Finance schema contract violation at  (keyword=additionalProperties)" + context),
                dataSite("post-sanitize violation of a masked value", ibanPattern,
                        guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "Open Finance schema contract violation at /debtor/iban (keyword=pattern)" + context),
                dataSite("post-sanitize violation of a hashed value", hashedTooLong,
                        guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "Open Finance schema contract violation at /customerId (keyword=maxLength)" + context),
                dataSite("textual-value rule", hashedAmount, guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "PII policy requires a textual value at amount" + context),
                dataSite("conflicting policy", conflicting, guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "Conflicting PII policy at debtor.iban" + context),
                dataSite("overlay shape drift", hashing, guardRecord(shapeDrift, "RESTRICTED", EVENT_ID),
                        "Sanitized value no longer matches the source shape at debtor.iban" + context),
                dataSite("non-string map key", hashing, guardRecord(integerKey, "RESTRICTED", EVENT_ID),
                        "JSON object keys must be strings" + context),
                dataSite("unserializable sanitized payload", hashing, guardRecord(
                        GUARD_PAYLOAD.replace("{", "{\"fee\":1e999999,"), "RESTRICTED", EVENT_ID),
                        "Unable to serialize sanitized Open Finance payload" + context),
                dataSite("unconfigured transform", null, guardRecord(GUARD_PAYLOAD, "RESTRICTED", EVENT_ID),
                        "OpenFinancePiiMasking is not configured" + context),
                dataSite("event id header holding a payload value", hashing, guardRecord(GUARD_PAYLOAD, null, GUARD_IBAN),
                        "Required data-classification header is missing [lsn=" + GUARD_LSN + "]"),
                configSite("salt shorter than 16 bytes",
                        withEntry(hashing, "hash.salt", GUARD_SHORT_SALT), "must contain at least 16 UTF-8 bytes"),
                configSite("malformed policy rule",
                        withEntry(hashing, "policy.rules", "RESTRICTED|HASH"), "expected CLASSIFICATION|ACTION|path"),
                configSite("policy rule for an unapproved classification",
                        withEntry(hashing, "policy.rules", "PUBLIC|HASH|**.customerId"), "classification is not allowed"),
                configSite("unknown policy action",
                        withEntry(hashing, "policy.rules", "RESTRICTED|REMOVE|**.customerId"), "action must be MASK or HASH"),
                configSite("invalid policy path",
                        withEntry(hashing, "policy.rules", "RESTRICTED|HASH|customer..id"), "path contains an invalid segment"),
                configSite("blank policy path",
                        withEntry(hashing, "policy.rules", "RESTRICTED|HASH| "), "path must not be blank"),
                configSite("no allowed classification",
                        withEntry(hashing, "allowed.classifications", " "), "at least one value is required"),
                configSite("blank classification header",
                        withEntry(hashing, "classification.header", " "), "must not be blank"),
                configSite("blank mask replacement",
                        withEntry(hashing, "mask.replacement", " "), "must not be blank"),
                configSite("inline and resource contracts",
                        withEntry(hashing, "contract.schema.resource", PAYMENT_SCHEMA), "Exactly one of contract.schema"),
                configSite("missing contract resource", withEntry(withEntry(hashing, "contract.schema", ""),
                        "contract.schema.resource", "missing-schema.json"), "resource was not found"),
                configSite("unreadable inline contract",
                        withEntry(hashing, "contract.schema", "{not-a-schema"), "Unable to load the Open Finance schema contract")
        );
    }

    /**
     * No exception from any throw site carries the salt, a payload value or a salted hash, anywhere in
     * the rendered stack trace that Connect logs and returns in the task status (HLD 11.3, 11.5;
     * Principles 7 item 6). Each case first proves it reached the intended throw site.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("throwSites")
    void noExceptionMessageContainsSaltOrPayloadValues(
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
        assertThat(trace.toString()).as(site).doesNotContain(
                GUARD_SALT, GUARD_SHORT_SALT, GUARD_IBAN, GUARD_CUSTOMER_ID, GUARD_AMOUNT, "123456789012345", "sha256:");
    }

    private static Arguments dataSite(String site, Map<String, Object> config, SourceRecord record, String message) {
        ThrowingCallable action = () -> {
            OpenFinancePiiMasking<SourceRecord> guarded = new OpenFinancePiiMasking<>();
            try {
                if (config != null) {
                    guarded.configure(config);
                }
                guarded.apply(record);
            } finally {
                guarded.close();
            }
        };
        return Arguments.of(site, action, DataException.class, message);
    }

    private static Arguments configSite(String site, Map<String, Object> config, String fragment) {
        ThrowingCallable action = () -> {
            OpenFinancePiiMasking<SourceRecord> guarded = new OpenFinancePiiMasking<>();
            try {
                guarded.configure(config);
            } finally {
                guarded.close();
            }
        };
        return Arguments.of(site, action, ConfigException.class, fragment);
    }

    private static Map<String, Object> guardConfig(String contract, String... rules) {
        Map<String, Object> config = new HashMap<>();
        config.put("allowed.classifications", "CONFIDENTIAL,RESTRICTED");
        config.put("policy.rules", List.of(rules));
        config.put("contract.schema", contract);
        config.put("hash.salt", GUARD_SALT);
        return config;
    }

    private static Map<String, Object> withEntry(Map<String, Object> config, String key, Object value) {
        Map<String, Object> copy = new HashMap<>(config);
        copy.put(key, value);
        return copy;
    }

    /** A provider record carrying the EventRouter {@code id} header and a source-offset LSN. */
    private static SourceRecord guardRecord(Object value, String classification, String eventId) {
        ConnectHeaders headers = new ConnectHeaders();
        headers.addString("id", eventId);
        if (classification != null) {
            headers.addString("dataClassification", classification);
        }
        Schema valueSchema = value instanceof String ? Schema.STRING_SCHEMA
                : value instanceof byte[] ? Schema.BYTES_SCHEMA : null;
        return new SourceRecord(Map.of("server", "opf"), Map.of("lsn", GUARD_LSN), "openfinance.provider.payment.v1",
                0, Schema.STRING_SCHEMA, "PAY-1", valueSchema, value, 1L, headers);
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

    private void configurePaymentContract() {
        transform.configure(Map.of(
                "allowed.classifications", "CONFIDENTIAL",
                "policy.rules", "CONFIDENTIAL|MASK|**.debtorAccountReference,"
                        + "CONFIDENTIAL|MASK|**.creditorAccountReference",
                "contract.schema.resource", PAYMENT_SCHEMA
        ));
    }

    /**
     * The committed {@code transforms.privacy.*} sub-configuration as Connect hands it to the SMT:
     * predicate and negate removed, the salt resolved to a test value.
     */
    private static Map<String, Object> committedPrivacyConfig(Definition definition) {
        Map<String, String> privacy = new LinkedHashMap<>();
        definition.load().forEach((key, value) -> {
            if (key.startsWith(PRIVACY_PREFIX)) {
                privacy.put(key, value);
            }
        });
        Map<String, Object> config = new HashMap<>(ConnectorConfigs.withPrefix(
                ConnectorConfigs.resolve(privacy, Map.of("OPF_PII_HASH_SALT", SALT)), PRIVACY_PREFIX));
        config.remove("predicate");
        config.remove("negate");
        return config;
    }

    /** The canonical payment contract without the const on the account references. */
    private static String paymentContractWithoutConst() throws Exception {
        ObjectNode contract = (ObjectNode) OBJECT_MAPPER.readTree(Files.readString(ConnectorConfigs.repositoryRoot()
                .resolve("contracts/events/open-finance/payment-submitted-v1.schema.json")));
        for (String reference : List.of("debtorAccountReference", "creditorAccountReference")) {
            assertThat(((ObjectNode) contract.path("properties").path(reference)).remove("const"))
                    .as("canonical const on %s", reference)
                    .isNotNull();
        }
        return OBJECT_MAPPER.writeValueAsString(contract);
    }

    private static String paymentWireValue(String amount) {
        return "{\"paymentId\":\"PAY-9F2C4D7E\",\"consentId\":\"CONSENT-3B6E1A2C\","
                + "\"status\":\"ACCEPTED_SETTLEMENT_IN_PROCESS\",\"amount\":" + amount + ",\"currency\":\"AED\","
                + "\"requestedExecutionDate\":\"2026-08-04\",\"debtorAccountReference\":\"[REDACTED]\","
                + "\"creditorAccountReference\":\"[REDACTED]\",\"occurredAt\":\"2026-08-03T03:00:00.123456Z\"}";
    }

    private static Struct logicalTypesStruct() {
        Schema accountSchema = SchemaBuilder.struct().field("iban", Schema.STRING_SCHEMA).build();
        Schema partySchema = SchemaBuilder.struct()
                .field("iban", Schema.STRING_SCHEMA)
                .field("role", Schema.STRING_SCHEMA)
                .build();
        Schema schema = SchemaBuilder.struct()
                .field("amount", Decimal.schema(2))
                .field("optionalAmount", Decimal.builder(2).optional().build())
                .field("occurredAt", Timestamp.SCHEMA)
                .field("executionDate", Date.SCHEMA)
                .field("cutOffTime", Time.SCHEMA)
                .field("debtor", accountSchema)
                .field("parties", SchemaBuilder.array(partySchema).build())
                .build();
        return new Struct(schema)
                .put("amount", new BigDecimal("100.10"))
                .put("optionalAmount", null)
                .put("occurredAt", new java.util.Date(TIMESTAMP_MILLIS))
                .put("executionDate", new java.util.Date(EPOCH_DAY * 86_400_000L))
                .put("cutOffTime", new java.util.Date(MILLIS_OF_DAY))
                .put("debtor", new Struct(accountSchema).put("iban", "AE000000000000000000001"))
                .put("parties", List.of(
                        new Struct(partySchema).put("iban", "AE000000000000000000002").put("role", "creditor"),
                        new Struct(partySchema).put("iban", "AE000000000000000000003")
                                .put("role", "ultimateCreditor")));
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
