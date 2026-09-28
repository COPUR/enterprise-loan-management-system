package com.enterprise.openfinance.connect.chain;

import io.debezium.data.Envelope;
import io.debezium.data.Json;
import io.debezium.data.Uuid;
import io.debezium.heartbeat.HeartbeatImpl;
import io.debezium.schema.SchemaFactory;
import io.debezium.schema.SchemaNameAdjuster;
import io.debezium.time.ZonedTimestamp;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.source.SourceRecord;

import java.time.Instant;
import java.util.Map;

/**
 * Builds the source records the Debezium 3.6 PostgreSQL connector emits for the Open Finance outbox
 * tables, with the column types Debezium derives from the V1 migrations: UUID columns as
 * {@code io.debezium.data.Uuid}, the JSONB payload as {@code io.debezium.data.Json} text and
 * TIMESTAMPTZ columns as {@code io.debezium.time.ZonedTimestamp}.
 */
final class DebeziumRecords {

    static final OutboxTable PAYMENT_OUTBOX = new OutboxTable("opf", "open_finance", "event_outbox");
    static final OutboxTable CONSENT_OUTBOX = new OutboxTable("opf-consent", "consent_authorization", "event_outbox");

    private static final Instant CAPTURED_AT = Instant.parse("2026-08-03T03:00:00.200Z");
    private static final Schema SOURCE_SCHEMA = SchemaFactory.get().sourceInfoSchemaBuilder()
            .name("io.debezium.connector.postgresql.Source")
            .field("schema", Schema.STRING_SCHEMA)
            .field("table", Schema.STRING_SCHEMA)
            .field("txId", Schema.OPTIONAL_INT64_SCHEMA)
            .field("lsn", Schema.OPTIONAL_INT64_SCHEMA)
            .field("xmin", Schema.OPTIONAL_INT64_SCHEMA)
            .build();

    private DebeziumRecords() {
    }

    static SourceRecord insert(OutboxTable table, OutboxRow row, long lsn) {
        return change(table, row, lsn, table.envelope().create(table.after(row), source(table, lsn), CAPTURED_AT));
    }

    static SourceRecord update(OutboxTable table, OutboxRow row, long lsn) {
        return change(table, row, lsn,
                table.envelope().update(table.after(row), table.after(row), source(table, lsn), CAPTURED_AT));
    }

    static SourceRecord delete(OutboxTable table, OutboxRow row, long lsn) {
        return change(table, row, lsn, table.envelope().delete(table.after(row), source(table, lsn), CAPTURED_AT));
    }

    /**
     * The heartbeat topic Debezium derives from a connector configuration
     * ({@code AbstractTopicNamingStrategy.heartbeatTopic}): {@code topic.heartbeat.name} when set,
     * otherwise {@code <topic.heartbeat.prefix>.<topic.prefix>} with Debezium's default prefix.
     */
    static String heartbeatTopic(Map<String, String> config) {
        String fullName = config.get("topic.heartbeat.name");
        if (fullName != null && !fullName.isEmpty()) {
            return fullName;
        }
        return config.getOrDefault("topic.heartbeat.prefix", "__debezium-heartbeat") + "." + config.get("topic.prefix");
    }

    /** A heartbeat exactly as {@code HeartbeatImpl} builds it: no headers, serverName key, ts_ms value. */
    static SourceRecord heartbeat(String topic, String serverName, long lsn) {
        Schema keySchema = SchemaFactory.get().heartbeatKeySchema(SchemaNameAdjuster.NO_OP);
        Schema valueSchema = SchemaFactory.get().heartbeatValueSchema(SchemaNameAdjuster.NO_OP);
        Struct key = new Struct(keySchema).put(HeartbeatImpl.SERVER_NAME_KEY, serverName);
        Struct value = new Struct(valueSchema).put("ts_ms", CAPTURED_AT.toEpochMilli());
        return new SourceRecord(Map.of("server", serverName), Map.of("lsn", lsn), topic, 0,
                keySchema, key, valueSchema, value);
    }

    private static SourceRecord change(OutboxTable table, OutboxRow row, long lsn, Struct envelope) {
        Struct key = new Struct(table.keySchema()).put("id", row.id());
        return new SourceRecord(
                Map.of("server", table.topicPrefix()),
                Map.of("lsn", lsn, "txId", 7_001L, "ts_usec", CAPTURED_AT.toEpochMilli() * 1_000),
                table.topic(),
                null,
                table.keySchema(),
                key,
                table.envelope().schema(),
                envelope
        );
    }

    private static Struct source(OutboxTable table, long lsn) {
        return new Struct(SOURCE_SCHEMA)
                .put("version", "3.6.0.Final")
                .put("connector", "postgresql")
                .put("name", table.topicPrefix())
                .put("ts_ms", CAPTURED_AT.toEpochMilli())
                .put("snapshot", "false")
                .put("db", "openfinance")
                .put("sequence", "[null,\"" + lsn + "\"]")
                .put("schema", table.schema())
                .put("table", table.table())
                .put("txId", 7_001L)
                .put("lsn", lsn);
    }

    /** One captured outbox table and the schemas Debezium derives for it. */
    record OutboxTable(String topicPrefix, String schema, String table) {

        String topic() {
            return topicPrefix + "." + schema + "." + table;
        }

        Schema keySchema() {
            return SchemaBuilder.struct()
                    .name(topic() + ".Key")
                    .field("id", Uuid.schema())
                    .build();
        }

        Schema valueSchema() {
            return SchemaBuilder.struct()
                    .name(topic() + ".Value")
                    .optional()
                    .field("id", Uuid.schema())
                    .field("idempotency_key", Uuid.schema())
                    .field("aggregate_type", Schema.STRING_SCHEMA)
                    .field("aggregate_id", Schema.STRING_SCHEMA)
                    .field("event_type", Schema.STRING_SCHEMA)
                    .field("contract_name", Schema.STRING_SCHEMA)
                    .field("contract_version", Schema.STRING_SCHEMA)
                    .field("payload", Json.schema())
                    .field("tenant_id", Schema.STRING_SCHEMA)
                    .field("correlation_id", Schema.STRING_SCHEMA)
                    .field("causation_id", Schema.OPTIONAL_STRING_SCHEMA)
                    .field("traceparent", Schema.OPTIONAL_STRING_SCHEMA)
                    .field("data_classification", Schema.STRING_SCHEMA)
                    .field("occurred_at", ZonedTimestamp.schema())
                    .field("created_at", ZonedTimestamp.schema())
                    .build();
        }

        Envelope envelope() {
            return Envelope.defineSchema()
                    .withName(topic() + ".Envelope")
                    .withRecord(valueSchema())
                    .withSource(SOURCE_SCHEMA)
                    .build();
        }

        Struct after(OutboxRow row) {
            return new Struct(valueSchema())
                    .put("id", row.id())
                    .put("idempotency_key", row.idempotencyKey())
                    .put("aggregate_type", row.aggregateType())
                    .put("aggregate_id", row.aggregateId())
                    .put("event_type", row.eventType())
                    .put("contract_name", row.contractName())
                    .put("contract_version", row.contractVersion())
                    .put("payload", row.payload())
                    .put("tenant_id", row.tenantId())
                    .put("correlation_id", row.correlationId())
                    .put("causation_id", row.causationId())
                    .put("traceparent", row.traceparent())
                    .put("data_classification", row.dataClassification())
                    .put("occurred_at", row.occurredAt())
                    .put("created_at", row.occurredAt());
        }
    }

    /** One outbox row; all values are synthetic. */
    record OutboxRow(
            String id,
            String idempotencyKey,
            String aggregateType,
            String aggregateId,
            String eventType,
            String contractName,
            String contractVersion,
            String payload,
            String tenantId,
            String correlationId,
            String causationId,
            String traceparent,
            String dataClassification,
            String occurredAt
    ) {

        OutboxRow withPayload(String replacement) {
            return new OutboxRow(id, idempotencyKey, aggregateType, aggregateId, eventType, contractName,
                    contractVersion, replacement, tenantId, correlationId, causationId, traceparent,
                    dataClassification, occurredAt);
        }

        OutboxRow withDataClassification(String replacement) {
            return new OutboxRow(id, idempotencyKey, aggregateType, aggregateId, eventType, contractName,
                    contractVersion, payload, tenantId, correlationId, causationId, traceparent,
                    replacement, occurredAt);
        }
    }
}
