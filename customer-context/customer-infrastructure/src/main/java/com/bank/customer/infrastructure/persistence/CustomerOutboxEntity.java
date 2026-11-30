package com.bank.customer.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "event_outbox", schema = "customer_service")
class CustomerOutboxEntity {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, updatable = false, unique = true)
    private UUID idempotencyKey;

    @Column(name = "aggregate_type", nullable = false, updatable = false, length = 80)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, updatable = false, length = 160)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 160)
    private String eventType;

    @Column(name = "contract_name", nullable = false, updatable = false, length = 200)
    private String contractName;

    @Column(name = "contract_version", nullable = false, updatable = false, length = 32)
    private String contractVersion;

    @Column(name = "topic_name", nullable = false, updatable = false, length = 240)
    private String topicName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 160)
    private String correlationId;

    @Column(name = "tenant_id", nullable = false, updatable = false, length = 120)
    private String tenantId;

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

    protected CustomerOutboxEntity() {
    }

    CustomerOutboxEntity(
            UUID id,
            String aggregateId,
            String eventType,
            String contractName,
            String topicName,
            Map<String, Object> payload,
            String correlationId,
            String tenantId,
            String causationId,
            String traceparent,
            Instant occurredAt
    ) {
        this.id = id;
        this.idempotencyKey = id;
        this.aggregateType = "customer";
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.contractName = contractName;
        this.contractVersion = "1";
        this.topicName = topicName;
        this.payload = new LinkedHashMap<>(payload);
        this.correlationId = correlationId;
        this.tenantId = tenantId;
        this.causationId = causationId;
        this.traceparent = traceparent;
        this.dataClassification = "CONFIDENTIAL";
        this.occurredAt = occurredAt;
        this.createdAt = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getContractName() {
        return contractName;
    }

    Map<String, Object> getPayload() {
        return Map.copyOf(payload);
    }
}
