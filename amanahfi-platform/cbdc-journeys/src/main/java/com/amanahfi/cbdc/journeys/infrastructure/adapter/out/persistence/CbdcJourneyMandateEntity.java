package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Entity
@Table(name = "cbdc_journey_mandates")
public class CbdcJourneyMandateEntity {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() { };

    @Id
    @Column(name = "mandate_id", length = 128)
    private String mandateId;

    @Column(name = "agent_id", nullable = false, length = 128)
    private String agentId;

    @Column(name = "holder_wallet_id", nullable = false, length = 128)
    private String holderWalletId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private CbdcJourneyMandate.Status status;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "per_tx_cap_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger perTxCapMinor;

    @Column(name = "daily_cap_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger dailyCapMinor;

    @Column(name = "daily_spent_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger dailySpentMinor;

    @Column(name = "daily_window_utc_date", nullable = false)
    private LocalDate dailyWindowUtcDate;

    @Column(name = "hitl_threshold_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger hitlThresholdMinor;

    @Column(name = "allowed_journeys", nullable = false, length = 256)
    private String allowedJourneys;

    @Column(name = "allowed_counterparties", nullable = false, length = 4000)
    private String allowedCounterparties;

    @Column(name = "allowed_corridors", nullable = false, length = 4000)
    private String allowedCorridors;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_reason", length = 256)
    private String revocationReason;

    @Version
    private Long version;

    protected CbdcJourneyMandateEntity() {
    }

    public static CbdcJourneyMandateEntity fromDomain(CbdcJourneyMandate m) {
        CbdcJourneyMandateEntity e = new CbdcJourneyMandateEntity();
        e.mandateId = m.getMandateId();
        e.agentId = m.getAgentId();
        e.holderWalletId = m.getHolderWalletId();
        e.status = m.getStatus();
        e.currency = m.getCurrency();
        e.perTxCapMinor = m.getPerTxCapMinor();
        e.dailyCapMinor = m.getDailyCapMinor();
        e.dailySpentMinor = m.getDailySpentMinor();
        e.dailyWindowUtcDate = m.getDailyWindowUtcDate();
        e.hitlThresholdMinor = m.getHitlThresholdMinor();
        e.allowedJourneys = m.getAllowedJourneys().stream().map(CbdcJourneyCode::wireCode).collect(Collectors.joining(","));
        e.allowedCounterparties = writeJsonSet(m.getAllowedCounterparties());
        e.allowedCorridors = writeJsonSet(m.getAllowedCorridors());
        e.expiresAt = m.getExpiresAt();
        e.revokedAt = m.getRevokedAt();
        e.revocationReason = m.getRevocationReason();
        e.version = m.getVersion();
        return e;
    }

    public CbdcJourneyMandate toDomain() {
        Set<CbdcJourneyCode> journeys = Arrays.stream(allowedJourneys.split(","))
                .filter(s -> !s.isBlank())
                .map(CbdcJourneyCode::fromWireCode)
                .collect(Collectors.toSet());
        Set<String> counterparties = readJsonSet(allowedCounterparties);
        Set<String> corridors = readJsonSet(allowedCorridors);
        return new CbdcJourneyMandate(
                mandateId, agentId, holderWalletId, status, currency,
                perTxCapMinor, dailyCapMinor, dailySpentMinor, dailyWindowUtcDate,
                hitlThresholdMinor, journeys, counterparties, corridors,
                expiresAt, revokedAt, revocationReason, version
        );
    }

    private static String writeJsonSet(Set<String> values) {
        try {
            return JSON_MAPPER.writeValueAsString(values == null ? List.of() : values.stream().sorted().toList());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize mandate allow-list", ex);
        }
    }

    private static Set<String> readJsonSet(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        try {
            return new LinkedHashSet<>(JSON_MAPPER.readValue(raw, STRING_LIST_TYPE));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize mandate allow-list", ex);
        }
    }
}
