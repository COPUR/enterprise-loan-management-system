package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "event_outbox", schema = "open_finance")
public class EventOutboxEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, updatable = false, unique = true)
    private UUID idempotencyKey;

    @Column(name = "aggregate_type", nullable = false, updatable = false, length = 120)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, updatable = false, length = 160)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 160)
    private String eventType;

    @Column(name = "contract_name", nullable = false, updatable = false, length = 200)
    private String contractName;

    @Column(name = "contract_version", nullable = false, updatable = false, length = 32)
    private String contractVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "tenant_id", nullable = false, updatable = false, length = 120)
    private String tenantId;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 160)
    private String correlationId;

    @Column(name = "causation_id", updatable = false, length = 160)
    private String causationId;

    @Column(name = "traceparent", updatable = false, length = 160)
    private String traceparent;

    @Column(name = "data_classification", nullable = false, updatable = false, length = 32)
    private String dataClassification;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EventOutboxEntity() {
    }

    public EventOutboxEntity(
            UUID id,
            UUID idempotencyKey,
            String aggregateType,
            String aggregateId,
            String eventType,
            String contractName,
            String contractVersion,
            Map<String, Object> payload,
            String tenantId,
            String correlationId,
            String causationId,
            String traceparent,
            String dataClassification,
            Instant occurredAt,
            Instant createdAt
    ) {
        this.id = Objects.requireNonNull(id, "id is required");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        this.aggregateType = Objects.requireNonNull(aggregateType, "aggregateType is required");
        this.aggregateId = Objects.requireNonNull(aggregateId, "aggregateId is required");
        this.eventType = Objects.requireNonNull(eventType, "eventType is required");
        this.contractName = Objects.requireNonNull(contractName, "contractName is required");
        this.contractVersion = Objects.requireNonNull(contractVersion, "contractVersion is required");
        this.payload = new LinkedHashMap<>(Objects.requireNonNull(payload, "payload is required"));
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId is required");
        this.correlationId = Objects.requireNonNull(correlationId, "correlationId is required");
        this.causationId = causationId;
        this.traceparent = traceparent;
        this.dataClassification = Objects.requireNonNull(dataClassification, "dataClassification is required");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt is required");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
    }

    public UUID getId() {
        return id;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getContractName() {
        return contractName;
    }

    public String getContractVersion() {
        return contractVersion;
    }

    public Map<String, Object> getPayload() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getCausationId() {
        return causationId;
    }

    public String getTraceparent() {
        return traceparent;
    }

    public String getDataClassification() {
        return dataClassification;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
