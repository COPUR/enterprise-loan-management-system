package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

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
@Table(name = "event_outbox", schema = "consent_authorization")
public class ConsentOutboxJpaEntity {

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

    protected ConsentOutboxJpaEntity() {
    }

    public ConsentOutboxJpaEntity(
            UUID eventId,
            String aggregateId,
            String eventType,
            Map<String, Object> payload,
            String tenantId,
            String correlationId,
            String causationId,
            String traceparent,
            Instant occurredAt) {
        this.id = eventId;
        this.idempotencyKey = eventId;
        this.aggregateType = "consent";
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.contractName = "openfinance.consent-lifecycle";
        this.contractVersion = "1";
        this.payload = new LinkedHashMap<>(payload);
        this.tenantId = tenantId;
        this.correlationId = correlationId;
        this.causationId = causationId;
        this.traceparent = traceparent;
        this.dataClassification = "RESTRICTED";
        this.occurredAt = occurredAt;
        this.createdAt = occurredAt;
    }
}
