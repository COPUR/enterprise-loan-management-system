package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.header.ConnectHeaders;
import org.apache.kafka.connect.source.SourceRecord;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The canonical wire contracts under {@code contracts/events/open-finance} are the single contract
 * authority. The SMT jar must enforce byte-identical copies of them.
 */
class EventContractSchemasTest {

    private static final String REPOSITORY_ROOT = "openfinance.repositoryRoot";
    private static final String BUNDLED_SCHEMAS = "open-finance/schemas/";
    private static final String PAYMENT_SCHEMA = BUNDLED_SCHEMAS + "payment-submitted-v1.json";
    private static final String RAW_ACCOUNT = "AE000000000000000000001";
    private static final ObjectMapper DECIMAL_READER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();
    private static final SchemaRegistry SCHEMA_REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    @Test
    void bundledSchemasAreIdenticalToCanonicalContracts() throws IOException {
        List<Path> contracts = canonicalContracts();
        SoftAssertions softly = new SoftAssertions();
        softly.assertThat(contracts)
                .extracting(contract -> contract.getFileName().toString())
                .contains("payment-submitted-v1.schema.json", "consent-lifecycle-v1.schema.json");
        for (Path contract : contracts) {
            String resource = BUNDLED_SCHEMAS
                    + contract.getFileName().toString().replace(".schema.json", ".json");
            byte[] bundled = classpathBytes(resource);
            byte[] canonical = Files.readAllBytes(contract);
            softly.assertThat(new String(bundled, StandardCharsets.UTF_8))
                    .as("classpath copy %s of %s", resource, contract.getFileName())
                    .isEqualTo(new String(canonical, StandardCharsets.UTF_8));
            softly.assertThat(bundled).as("bytes of %s", resource).isEqualTo(canonical);
        }
        softly.assertAll();
    }

    @Test
    void paymentContractRequiresRedactedAccountReferences() {
        OpenFinancePiiMasking<SourceRecord> transform = new OpenFinancePiiMasking<>();
        transform.configure(Map.of(
                "allowed.classifications", "CONFIDENTIAL",
                "policy.rules", List.of(),
                "contract.schema.resource", PAYMENT_SCHEMA
        ));
        try {
            for (String field : List.of("debtorAccountReference", "creditorAccountReference")) {
                String rawReference = paymentWireValue().replace(
                        "\"" + field + "\":\"[REDACTED]\"", "\"" + field + "\":\"" + RAW_ACCOUNT + "\"");
                assertThat(rawReference).contains(RAW_ACCOUNT);
                assertThatThrownBy(() -> transform.apply(record(rawReference)))
                        .as(field)
                        .isInstanceOf(DataException.class)
                        .hasMessageContaining("schema contract violation")
                        .hasMessageContaining(field)
                        .hasMessageContaining("keyword=const")
                        .hasMessageNotContaining(RAW_ACCOUNT);
            }
            assertThatCode(() -> transform.apply(record(paymentWireValue()))).doesNotThrowAnyException();
        } finally {
            transform.close();
        }
    }

    @Test
    void wireExamplesValidateAgainstCanonicalContract() throws IOException {
        Schema contract = classpathSchema(PAYMENT_SCHEMA);
        Map<String, String> candidateByWire = Map.of(
                "payment-submitted-v1.wire.json", "payment-submitted-v1.outbox-candidate.json",
                "payment-submitted-v1.wire-scale.json", "payment-submitted-v1.outbox-candidate-scale.json"
        );
        for (Map.Entry<String, String> example : candidateByWire.entrySet()) {
            JsonNode wire = DECIMAL_READER.readTree(examples().resolve(example.getKey()).toFile());
            JsonNode candidate = DECIMAL_READER.readTree(examples().resolve(example.getValue()).toFile());

            List<Error> errors = contract.validate(wire, context -> context.executionConfig(
                    configuration -> configuration.formatAssertionsEnabled(true)));
            assertThat(errors).as(example.getKey()).isEmpty();
            assertThat(wire.has("tppId")).as(example.getKey()).isFalse();
            BigDecimal wireAmount = wire.path("amount").decimalValue();
            BigDecimal candidateAmount = candidate.path("amount").decimalValue();
            assertThat(wireAmount.equals(candidateAmount))
                    .as("%s amount %s must keep the candidate literal %s", example.getKey(),
                            wireAmount.toPlainString(), candidateAmount.toPlainString())
                    .isTrue();
        }
    }

    private static String paymentWireValue() {
        return "{\"paymentId\":\"PAY-9F2C4D7E\",\"consentId\":\"CONSENT-3B6E1A2C\","
                + "\"status\":\"ACCEPTED_SETTLEMENT_IN_PROCESS\",\"amount\":100.10,\"currency\":\"AED\","
                + "\"requestedExecutionDate\":\"2026-08-04\",\"debtorAccountReference\":\"[REDACTED]\","
                + "\"creditorAccountReference\":\"[REDACTED]\",\"occurredAt\":\"2026-08-03T03:00:00.123456Z\"}";
    }

    private static SourceRecord record(String value) {
        ConnectHeaders headers = new ConnectHeaders();
        headers.addString("dataClassification", "CONFIDENTIAL");
        return new SourceRecord(
                Map.of("server", "opf"),
                Map.of("lsn", 1L),
                "openfinance.provider.payment.v1",
                0,
                org.apache.kafka.connect.data.Schema.STRING_SCHEMA,
                "PAY-9F2C4D7E",
                org.apache.kafka.connect.data.Schema.STRING_SCHEMA,
                value,
                1L,
                headers
        );
    }

    private static List<Path> canonicalContracts() throws IOException {
        List<Path> contracts = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(contractsDirectory(), "*.schema.json")) {
            stream.forEach(contracts::add);
        }
        assertThat(contracts).as("canonical contracts").isNotEmpty();
        return contracts;
    }

    private static Path contractsDirectory() {
        String root = System.getProperty(REPOSITORY_ROOT);
        assertThat(root).as("system property " + REPOSITORY_ROOT).isNotBlank();
        return Path.of(root, "contracts", "events", "open-finance");
    }

    private static Path examples() {
        return contractsDirectory().resolve("examples");
    }

    private static byte[] classpathBytes(String resource) throws IOException {
        try (InputStream input = EventContractSchemasTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(input).as("classpath resource " + resource).isNotNull();
            return input.readAllBytes();
        }
    }

    private static Schema classpathSchema(String resource) throws IOException {
        return SCHEMA_REGISTRY.getSchema(
                new String(classpathBytes(resource), StandardCharsets.UTF_8), InputFormat.JSON);
    }
}
