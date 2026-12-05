package com.amanahfi.payments.cbdc.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cbdc_mvp_domain_events")
public class CbdcMvpEventJpaEntity {

    @Id
    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "topic", nullable = false, length = 128)
    private String topic;

    @Column(name = "aggregate_id", nullable = false, length = 128)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "mandate_id", length = 128)
    private String mandateId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected CbdcMvpEventJpaEntity() {
    }

    public CbdcMvpEventJpaEntity(
        String eventId,
        String topic,
        String aggregateId,
        String eventType,
        String mandateId,
        String traceparent,
        String payloadJson,
        Instant occurredAt
    ) {
        this.eventId = eventId;
        this.topic = topic;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.mandateId = mandateId;
        this.traceparent = traceparent;
        this.payloadJson = payloadJson;
        this.occurredAt = occurredAt;
    }

    public String getEventId() {
        return eventId;
    }

    public String getTopic() {
        return topic;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getMandateId() {
        return mandateId;
    }

    public String getTraceparent() {
        return traceparent;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
