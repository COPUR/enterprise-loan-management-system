package com.enterprise.openfinance.connect.chain;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.enterprise.openfinance.connect.chain.ConnectorChain.WireRecord;
import com.enterprise.openfinance.connect.chain.DebeziumRecords.OutboxRow;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.config.ConfigException;
import org.apache.kafka.common.utils.Time;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.runtime.ConnectMetrics;
import org.apache.kafka.connect.runtime.SourceConnectorConfig;
import org.apache.kafka.connect.runtime.TransformationStage;
import org.apache.kafka.connect.runtime.isolation.Plugins;
import org.apache.kafka.connect.runtime.standalone.StandaloneConfig;
import org.apache.kafka.connect.source.SourceRecord;
import org.apache.kafka.connect.util.ConnectorTaskId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.enterprise.openfinance.connect.chain.ChainFixtures.decimal;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.example;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.object;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.resolvedConfig;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.without;
import static com.enterprise.openfinance.connect.chain.DebeziumRecords.PAYMENT_OUTBOX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Wire-level proof for the payment outbox connector (HLD 9, 10.1, 23.2): a realistic Debezium
 * insert goes through the committed connector definition, the real EventRouter and the configured
 * converters, and the produced bytes are compared with the canonical wire fixtures.
 */
class PaymentOutboxConnectorChainTest {

    private static final String PROVIDER_TOPIC = "openfinance.provider.payment.v1";
    private static final String EVENT_ID = "3f1c2b7a-8d4e-4f6a-9b2c-1e5d7a9c3b40";
    private static final long LSN = 24_023_128L;
    private static final String CONNECTOR_NAME = "open-finance-outbox-postgres";
    private static final String QUARANTINE_ENTRIES = "transforms.contract.quarantine.entries";
    private static final OutboxRow PAYMENT_ROW = new OutboxRow(
            EVENT_ID,
            EVENT_ID,
            "payment",
            "PAY-9F2C4D7E",
            "PaymentSubmitted",
            "openfinance.payment-submitted",
            "1",
            example("payment-submitted-v1.outbox-candidate.json"),
            "TENANT-0001",
            "CORR-5E8A1F3B",
            "6d2f8e1a-4b7c-4d9e-8f3a-2c1b5e7d9a60",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
            "CONFIDENTIAL",
            "2026-08-03T03:00:00.123456Z"
    );

    static Stream<Arguments> paymentCandidates() {
        return Stream.of(Definition.PAYMENT_LOCAL, Definition.PAYMENT_HELM).flatMap(definition -> Stream.of(
                Arguments.of(definition, "payment-submitted-v1.outbox-candidate.json",
                        "payment-submitted-v1.wire.json", "123456789012345.6789"),
                Arguments.of(definition, "payment-submitted-v1.outbox-candidate-scale.json",
                        "payment-submitted-v1.wire-scale.json", "100.10")
        ));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("paymentCandidates")
    void realisticPaymentCandidateIsPublishedAsExactWireContract(
            Definition definition,
            String candidate,
            String wireFixture,
            String amountLiteral
    ) throws Exception {
        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(definition))) {
            WireRecord wire = chain.publish(
                    DebeziumRecords.insert(PAYMENT_OUTBOX, PAYMENT_ROW.withPayload(example(candidate)), LSN));

            assertThat(wire).as("published record").isNotNull();
            assertThat(wire.topic()).isEqualTo(PROVIDER_TOPIC);
            assertThat(wire.key()).as("key bytes: raw UTF-8 aggregate id without JSON quoting")
                    .isEqualTo("PAY-9F2C4D7E".getBytes(StandardCharsets.UTF_8));

            String valueText = wire.valueText();
            assertThat(valueText).as("the exact NUMERIC literal is on the wire")
                    .contains("\"amount\":" + amountLiteral);
            assertThat(valueText).as("no raw account identifier or excluded field is on the wire")
                    .doesNotContain("AE000000000000000000001", "AE000000000000000000002", "TPP-0001",
                            "debtorAccountId", "creditorAccountIdentification", "tppId");

            ObjectNode published = object(valueText);
            ObjectNode expected = object(example(wireFixture));
            BigDecimal publishedAmount = decimal(published, "amount");
            BigDecimal expectedAmount = decimal(expected, "amount");
            // DecimalNode equality ignores scale, so the amount is compared with BigDecimal.equals.
            assertThat(publishedAmount.equals(expectedAmount))
                    .as("amount %s must equal %s including scale", publishedAmount.toPlainString(),
                            expectedAmount.toPlainString())
                    .isTrue();
            assertThat(without(published, "amount")).isEqualTo(without(expected, "amount"));

            assertThat(Map.of(
                    "id", wire.header("id"),
                    "idempotencyKey", wire.header("idempotencyKey"),
                    "eventType", wire.header("eventType"),
                    "contractName", wire.header("contractName"),
                    "contractVersion", wire.header("contractVersion"),
                    "tenantId", wire.header("tenantId"),
                    "correlationId", wire.header("correlationId"),
                    "causationId", wire.header("causationId"),
                    "traceparent", wire.header("traceparent"),
                    "dataClassification", wire.header("dataClassification")
            )).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "id", EVENT_ID,
                    "idempotencyKey", EVENT_ID,
                    "eventType", "PaymentSubmitted",
                    "contractName", "openfinance.payment-submitted",
                    "contractVersion", "1",
                    "tenantId", "TENANT-0001",
                    "correlationId", "CORR-5E8A1F3B",
                    "causationId", "6d2f8e1a-4b7c-4d9e-8f3a-2c1b5e7d9a60",
                    "traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                    "dataClassification", "CONFIDENTIAL"
            ));
        }
    }

    /**
     * Characterizes the representation Jackson 2 writes by default (dates as arrays, instants as
     * epoch decimals): the provider contract rejects it, so such a row would stop the task.
     */
    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void jackson2DefaultTemporalRepresentationFailsClosed(Definition definition) throws Exception {
        ObjectNode payload = object(example("payment-submitted-v1.outbox-candidate.json"));
        payload.putArray("requestedExecutionDate").add(2026).add(8).add(4);
        payload.put("occurredAt", new BigDecimal("1785726000.123456000"));
        OutboxRow row = PAYMENT_ROW.withPayload(ChainFixtures.EXACT.writeValueAsString(payload));

        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(definition))) {
            assertThatThrownBy(() -> chain.publish(DebeziumRecords.insert(PAYMENT_OUTBOX, row, LSN)))
                    .isInstanceOf(DataException.class)
                    .hasMessageContaining("schema contract violation")
                    .hasMessageNotContainingAny("2026", "1785726000", "123456789012345.6789",
                            "AE000000000000000000001", "PAY-9F2C4D7E", "CONSENT-3B6E1A2C");
        }
    }

    /**
     * Heartbeats advance the replication slot (HLD 3.1, 21.1). They carry no classification header,
     * so they must bypass the privacy SMT untouched and reach this connector's heartbeat topic.
     */
    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void heartbeatRecordsBypassPrivacyAndReachHeartbeatTopic(Definition definition) throws Exception {
        Map<String, String> config = resolvedConfig(definition);
        String heartbeatTopic = DebeziumRecords.heartbeatTopic(config);
        SourceRecord heartbeat = DebeziumRecords.heartbeat(heartbeatTopic, config.get("topic.prefix"), LSN);

        try (ConnectorChain chain = ConnectorChain.of(config)) {
            assertThat(chain.transform(heartbeat)).as("no transform touches a heartbeat").isSameAs(heartbeat);
            WireRecord wire = chain.publish(heartbeat);

            assertThat(wire).isNotNull();
            assertThat(wire.topic()).isEqualTo("open-finance-connect-heartbeat.opf");
        }
    }

    /** Records EventRouter passes through unrouted are still classified, so they fail closed. */
    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void unroutedRecordsWithoutClassificationFailClosed(Definition definition) throws Exception {
        Schema schema = SchemaBuilder.struct().name("opf.open_finance.other_table.Value")
                .field("id", Schema.STRING_SCHEMA)
                .field("debtorAccountId", Schema.STRING_SCHEMA)
                .build();
        SourceRecord unrouted = new SourceRecord(Map.of("server", "opf"), Map.of("lsn", LSN),
                "opf.open_finance.other_table", null, null, null, schema,
                new Struct(schema).put("id", "ROW-1").put("debtorAccountId", "AE000000000000000000001"));

        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(definition))) {
            assertThatThrownBy(() -> chain.publish(unrouted))
                    .isInstanceOf(DataException.class)
                    .hasMessage("Required data-classification header is missing [lsn=" + LSN + "]");
        }
    }

    static Stream<Arguments> unapprovedClassifications() {
        return Stream.of(Definition.PAYMENT_LOCAL, Definition.PAYMENT_HELM).flatMap(definition -> Stream.of(
                Arguments.of(definition, "PUBLIC", "Data classification is not approved: PUBLIC"),
                Arguments.of(definition, "", "Required data-classification header is missing")
        ));
    }

    /** A routed provider record is published only with an allow-listed classification (HLD 11.4). */
    @ParameterizedTest(name = "{0} [{1}]")
    @MethodSource("unapprovedClassifications")
    void routedProviderRecordWithUnapprovedClassificationFailsClosed(
            Definition definition,
            String classification,
            String expectedMessage
    ) throws Exception {
        OutboxRow row = PAYMENT_ROW.withDataClassification(classification);

        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(definition))) {
            assertThatThrownBy(() -> chain.publish(DebeziumRecords.insert(PAYMENT_OUTBOX, row, LSN)))
                    .isInstanceOf(DataException.class)
                    .hasMessage(expectedMessage + " [eventId=" + EVENT_ID + ", lsn=" + LSN + "]");
        }
    }

    /**
     * An approved quarantine entry drops the poison row in the contract SMT, before EventRouter and
     * the privacy SMT, so nothing is produced; without the entry the same row stops the task with its
     * event id and LSN (HLD 11.2, 14.2, XD-07).
     */
    @ParameterizedTest
    @EnumSource(value = Definition.class, names = {"PAYMENT_LOCAL", "PAYMENT_HELM"})
    void approvedQuarantineDropsPoisonRowBeforePrivacy(Definition definition) throws Exception {
        SourceRecord poison = DebeziumRecords.insert(PAYMENT_OUTBOX, poisonRow(), LSN);
        Map<String, String> quarantined = new HashMap<>(resolvedConfig(definition));
        quarantined.put(QUARANTINE_ENTRIES, EVENT_ID + "|" + LSN + "|CHG-1001");

        try (ConnectorChain chain = ConnectorChain.of(quarantined)) {
            assertThat(chain.publish(poison)).as("dropped, nothing produced").isNull();
        }
        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(definition))) {
            assertThatThrownBy(() -> chain.publish(poison))
                    .isInstanceOf(DataException.class)
                    .hasMessageStartingWith("Open Finance schema contract violation")
                    .hasMessageEndingWith(" [eventId=" + EVENT_ID + ", lsn=" + LSN + "]");
        }
    }

    /**
     * Connect 4.3 hands each transformation a PluginMetrics (KIP-877) in
     * {@code ConnectorConfig.transformationStages}, so the committed payment definition counts a
     * quarantined drop under the worker's connector, task and transformation tags plus the contract
     * tag only. The same config path validates entries, so a bad entry fails registration.
     */
    @Test
    void quarantinedDropIsCountedThroughConnectRuntimePluginMetrics() throws Exception {
        Map<String, String> config = new HashMap<>(resolvedConfig(Definition.PAYMENT_LOCAL));
        config.put("name", CONNECTOR_NAME);
        config.put(QUARANTINE_ENTRIES, EVENT_ID + "|" + LSN + "|CHG-1001");
        Plugins plugins = new Plugins(Map.of());
        ConnectMetrics connectMetrics = new ConnectMetrics("chain-test-worker", workerConfig(), Time.SYSTEM, "chain-test");
        MetricName dropped = new MetricName("quarantined-records-total", "plugins", "", new LinkedHashMap<>(Map.of(
                "connector", CONNECTOR_NAME, "task", "0", "transformation", "contract",
                "contract", "openfinance.payment-submitted:1")));
        try {
            List<TransformationStage<SourceRecord>> stages = new SourceConnectorConfig(plugins, config, false)
                    .transformationStages(plugins, new ConnectorTaskId(CONNECTOR_NAME, 0), connectMetrics);
            assertThat(connectMetrics.metrics().metric(dropped)).as("registered at task start").isNotNull();

            SourceRecord current = DebeziumRecords.insert(PAYMENT_OUTBOX, poisonRow(), LSN);
            for (TransformationStage<SourceRecord> stage : stages) {
                current = current == null ? null : stage.apply(current);
            }

            assertThat(current).as("dropped by the contract stage").isNull();
            assertThat(connectMetrics.metrics().metric(dropped).metricValue()).isEqualTo(1.0);
            assertThat(connectMetrics.metrics().metrics().keySet().stream()
                    .filter(name -> name.group().equals("plugins")))
                    .allSatisfy(name -> assertThat(name.tags())
                            .containsOnlyKeys("connector", "task", "transformation", "contract"));
            stages.forEach(TransformationStage::close);
            assertThat(connectMetrics.metrics().metric(dropped)).as("removed when the task stops").isNull();

            config.put(QUARANTINE_ENTRIES, EVENT_ID + "|" + LSN + "|approver@example.com");
            // ConfigDef.embed hands the transform's validator the unprefixed key name.
            assertThatThrownBy(() -> new SourceConnectorConfig(plugins, config, false))
                    .isInstanceOf(ConfigException.class)
                    .hasMessageStartingWith("Invalid value [entry 1] for configuration quarantine.entries")
                    .hasMessageNotContaining("approver@example.com");
        } finally {
            connectMetrics.stop();
        }
    }

    /** Jackson 2's default temporal rendering passes the contract SMT but fails the privacy schema. */
    private static OutboxRow poisonRow() throws Exception {
        ObjectNode payload = object(example("payment-submitted-v1.outbox-candidate.json"));
        payload.putArray("requestedExecutionDate").add(2026).add(8).add(4);
        return PAYMENT_ROW.withPayload(ChainFixtures.EXACT.writeValueAsString(payload));
    }

    private static StandaloneConfig workerConfig() throws Exception {
        Path offsets = Files.createTempFile("chain-test-offsets", ".dat");
        offsets.toFile().deleteOnExit();
        return new StandaloneConfig(Map.of(
                "bootstrap.servers", "localhost:9092",
                "key.converter", "org.apache.kafka.connect.storage.StringConverter",
                "value.converter", "org.apache.kafka.connect.storage.StringConverter",
                "offset.storage.file.filename", offsets.toString()));
    }

    /** The outbox is append-only (HLD 7.2, 22.1): maintenance updates and deletes publish nothing. */
    @Test
    void outboxUpdatesAndDeletesAreNotPublished() throws Exception {
        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(Definition.PAYMENT_LOCAL))) {
            assertThat(chain.publish(DebeziumRecords.update(PAYMENT_OUTBOX, PAYMENT_ROW, LSN)))
                    .as("op u").isNull();
            assertThat(chain.publish(DebeziumRecords.delete(PAYMENT_OUTBOX, PAYMENT_ROW, LSN)))
                    .as("op d").isNull();
        }
    }
}
