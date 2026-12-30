package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

@Entity
@Table(name = "cbdc_journey_outbox")
public class CbdcOutboxEntity implements Persistable<String> {

    @Transient
    private boolean isNewEntity = false;

    @Id
    @Column(name = "ce_id", length = 64)
    private String ceId;

    @Column(name = "topic", nullable = false, length = 128)
    private String topic;

    @Column(name = "ce_type", nullable = false, length = 128)
    private String ceType;

    @Column(name = "ce_specversion", nullable = false, length = 16)
    private String ceSpecversion;

    @Column(name = "ce_source", nullable = false, length = 128)
    private String ceSource;

    @Column(name = "ce_time", nullable = false)
    private Instant ceTime;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "mandate_id", nullable = false, length = 128)
    private String mandateId;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 16)
    private CbdcOutboxEvent.DeliveryStatus deliveryStatus;

    protected CbdcOutboxEntity() {
    }

    public static CbdcOutboxEntity fromDomain(CbdcOutboxEvent e) {
        CbdcOutboxEntity row = new CbdcOutboxEntity();
        row.isNewEntity = true;
        row.ceId = e.ceId();
        row.topic = e.topic();
        row.ceType = e.ceType();
        row.ceSpecversion = e.ceSpecversion();
        row.ceSource = e.ceSource();
        row.ceTime = e.ceTime();
        row.traceparent = e.traceparent();
        row.mandateId = e.mandateId();
        row.payloadJson = e.payloadJson();
        row.deliveryStatus = e.deliveryStatus();
        return row;
    }

    @Override
    public String getId() {
        return ceId;
    }

    @Override
    public boolean isNew() {
        return isNewEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNewEntity = false;
    }

    public CbdcOutboxEvent toDomain() {
        return new CbdcOutboxEvent(ceId, topic, ceType, ceSpecversion, ceSource, ceTime, traceparent, mandateId, payloadJson, deliveryStatus);
    }

    public void setDeliveryStatus(CbdcOutboxEvent.DeliveryStatus deliveryStatus) {
        this.deliveryStatus = deliveryStatus;
    }
}
