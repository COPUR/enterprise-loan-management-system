package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcIdempotencyRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cbdc_journey_idempotency")
public class CbdcIdempotencyEntity {

    @Id
    @Column(name = "composite_key", length = 256)
    private String compositeKey;

    @Column(name = "operation", nullable = false, length = 128)
    private String operation;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "denied", nullable = false)
    private boolean denied;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "error_code", length = 128)
    private String errorCode;

    @Column(name = "error_detail", length = 500)
    private String errorDetail;

    @Lob
    @Column(name = "response_json")
    private String responseJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected CbdcIdempotencyEntity() {
    }

    public static String compositeKey(String operation, String key) {
        return operation + "::" + key;
    }

    public static CbdcIdempotencyEntity fromDomain(CbdcIdempotencyRecord r) {
        CbdcIdempotencyEntity e = new CbdcIdempotencyEntity();
        e.compositeKey = compositeKey(r.operation(), r.idempotencyKey());
        e.operation = r.operation();
        e.idempotencyKey = r.idempotencyKey();
        e.requestHash = r.requestHash();
        e.denied = r.denied();
        e.httpStatus = r.httpStatus();
        e.errorCode = r.errorCode();
        e.errorDetail = r.errorDetail();
        e.responseJson = r.responseJson();
        e.createdAt = r.createdAt();
        e.expiresAt = r.expiresAt();
        return e;
    }

    public CbdcIdempotencyRecord toDomain() {
        return new CbdcIdempotencyRecord(
                operation, idempotencyKey, requestHash, denied, httpStatus,
                errorCode, errorDetail, responseJson, createdAt, expiresAt
        );
    }
}
