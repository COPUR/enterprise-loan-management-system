package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.out.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SpringDataCbdcJisrKazakhstanSettlementRepository
        extends JpaRepository<CbdcJisrKazakhstanSettlementEntity, String> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO cbdc_journey_audits
            (audit_id, journey_code, decision, reason, agent_id, mandate_id, wallet_id, traceparent, occurred_at)
            VALUES (:auditId, :journeyCode, :decision, :reason, :agentId, :mandateId, :walletId, :traceparent, :occurredAt)
            """, nativeQuery = true)
    int insertAuditDirect(
            @Param("auditId") String auditId,
            @Param("journeyCode") String journeyCode,
            @Param("decision") String decision,
            @Param("reason") String reason,
            @Param("agentId") String agentId,
            @Param("mandateId") String mandateId,
            @Param("walletId") String walletId,
            @Param("traceparent") String traceparent,
            @Param("occurredAt") Instant occurredAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO cbdc_journey_outbox
            (ce_id, topic, ce_type, ce_specversion, ce_source, ce_time, traceparent, mandate_id, payload_json, delivery_status)
            VALUES (:ceId, :topic, :ceType, :ceSpecversion, :ceSource, :ceTime, :traceparent, :mandateId, :payloadJson, :deliveryStatus)
            """, nativeQuery = true)
    int insertOutboxDirect(
            @Param("ceId") String ceId,
            @Param("topic") String topic,
            @Param("ceType") String ceType,
            @Param("ceSpecversion") String ceSpecversion,
            @Param("ceSource") String ceSource,
            @Param("ceTime") Instant ceTime,
            @Param("traceparent") String traceparent,
            @Param("mandateId") String mandateId,
            @Param("payloadJson") String payloadJson,
            @Param("deliveryStatus") String deliveryStatus
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO cbdc_ledger_entries
            (entry_id, execution_id, entry_type, wallet_id, deposit_account_id, amount_minor, currency, balance_after_minor, traceparent, occurred_at, transfer_id)
            VALUES (:entryId, :executionId, :entryType, :walletId, :depositAccountId, :amountMinor, :currency, :balanceAfterMinor, :traceparent, :occurredAt, :transferId)
            """, nativeQuery = true)
    int insertLedgerEntryDirect(
            @Param("entryId") String entryId,
            @Param("executionId") String executionId,
            @Param("entryType") String entryType,
            @Param("walletId") String walletId,
            @Param("depositAccountId") String depositAccountId,
            @Param("amountMinor") java.math.BigInteger amountMinor,
            @Param("currency") String currency,
            @Param("balanceAfterMinor") java.math.BigInteger balanceAfterMinor,
            @Param("traceparent") String traceparent,
            @Param("occurredAt") Instant occurredAt,
            @Param("transferId") String transferId
    );

    Optional<CbdcJisrKazakhstanSettlementEntity> findByCorridorIdAndIdempotencyKey(
            String corridorId,
            String idempotencyKey
    );

    @Query("""
            SELECT s FROM CbdcJisrKazakhstanSettlementEntity s
            WHERE s.corridorId = :corridorId
            ORDER BY s.createdAt DESC, s.settlementId DESC
            """)
    List<CbdcJisrKazakhstanSettlementEntity> findInitialPageByCorridor(
            @Param("corridorId") String corridorId,
            Pageable pageable
    );

    @Query("""
            SELECT s FROM CbdcJisrKazakhstanSettlementEntity s
            WHERE s.corridorId = :corridorId
              AND (s.createdAt < :cursorCreatedAt
                   OR (s.createdAt = :cursorCreatedAt AND s.settlementId < :cursorSettlementId))
            ORDER BY s.createdAt DESC, s.settlementId DESC
            """)
    List<CbdcJisrKazakhstanSettlementEntity> findNextPageByCorridor(
            @Param("corridorId") String corridorId,
            @Param("cursorCreatedAt") Instant cursorCreatedAt,
            @Param("cursorSettlementId") String cursorSettlementId,
            Pageable pageable
    );
}
