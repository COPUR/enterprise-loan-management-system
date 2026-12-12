package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisoryReportResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

@Entity
@Table(name = "cbdc_supervisory_reports")
public class CbdcSupervisoryReportEntity {

    @Id
    @Column(name = "report_id", length = 128)
    private String reportId;

    @Column(name = "observer_subject", nullable = false, length = 128)
    private String observerSubject;

    @Column(name = "active_wallets", nullable = false)
    private long activeWallets;

    @Column(name = "frozen_wallets", nullable = false)
    private long frozenWallets;

    @Column(name = "online_circulation_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger onlineCirculationMinor;

    @Column(name = "offline_float_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger offlineFloatMinor;

    @Column(name = "total_daily_spent_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger totalDailySpentMinor;

    @Column(name = "settled_interbank_count", nullable = false)
    private long settledInterbankCount;

    @Column(name = "audited_decision_count", nullable = false)
    private long auditedDecisionCount;

    @Column(name = "frozen_wallet_ids_json", nullable = false, columnDefinition = "TEXT")
    private String frozenWalletIdsJson;

    @Column(name = "near_limit_wallet_ids_json", nullable = false, columnDefinition = "TEXT")
    private String nearLimitWalletIdsJson;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    public static CbdcSupervisoryReportEntity fromDomain(CbdcSupervisoryReportResult r, ObjectMapper om) {
        CbdcSupervisoryReportEntity e = new CbdcSupervisoryReportEntity();
        e.reportId = r.reportId();
        e.observerSubject = r.observerSubject();
        e.activeWallets = r.activeWallets();
        e.frozenWallets = r.frozenWallets();
        e.onlineCirculationMinor = r.onlineCirculationMinor();
        e.offlineFloatMinor = r.offlineFloatMinor();
        e.totalDailySpentMinor = r.totalDailySpentMinor();
        e.settledInterbankCount = r.settledInterbankCount();
        e.auditedDecisionCount = r.auditedDecisionCount();
        try {
            e.frozenWalletIdsJson = om.writeValueAsString(r.frozenWalletIds());
            e.nearLimitWalletIdsJson = om.writeValueAsString(r.nearDailyLimitWalletIds());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize supervisory wallet lists", ex);
        }
        e.auditId = r.auditId();
        e.eventId = r.eventId();
        e.traceparent = r.traceparent();
        e.observedAt = r.observedAt();
        return e;
    }

    public CbdcSupervisoryReportResult toDomain(ObjectMapper om) {
        try {
            List<String> frozen = om.readValue(frozenWalletIdsJson, new TypeReference<>() {});
            List<String> nearLimit = om.readValue(nearLimitWalletIdsJson, new TypeReference<>() {});
            return new CbdcSupervisoryReportResult(
                    reportId,
                    observerSubject,
                    activeWallets + frozenWallets,
                    activeWallets,
                    frozenWallets,
                    frozen,
                    onlineCirculationMinor,
                    offlineFloatMinor,
                    onlineCirculationMinor.add(offlineFloatMinor),
                    totalDailySpentMinor,
                    settledInterbankCount,
                    auditedDecisionCount,
                    nearLimit,
                    auditId,
                    eventId,
                    traceparent,
                    observedAt
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize supervisory wallet lists", ex);
        }
    }
}
