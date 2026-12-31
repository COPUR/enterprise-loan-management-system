package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeSettlementRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class JpaCbdcIndiaBridgeSettlementAdapter implements CbdcIndiaBridgeSettlementRepository {

    private final SpringDataCbdcIndiaBridgeSettlementRepository jpaRepository;

    public JpaCbdcIndiaBridgeSettlementAdapter(
            SpringDataCbdcIndiaBridgeSettlementRepository jpaRepository
    ) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public CbdcIndiaBridgeSettlement save(CbdcIndiaBridgeSettlement settlement) {
        if (settlement.version() == null) {
            CbdcIndiaBridgeSettlementEntity created =
                    jpaRepository.saveAndFlush(CbdcIndiaBridgeSettlementEntity.fromDomain(settlement));
            return created.toDomain();
        }
        CbdcIndiaBridgeSettlementEntity managed = jpaRepository.findById(settlement.settlementId())
                .orElseGet(() -> CbdcIndiaBridgeSettlementEntity.fromDomain(settlement));
        managed.applyStateFromDomain(settlement);
        return jpaRepository.saveAndFlush(managed).toDomain();
    }

    @Override
    public void insertAuditAppendOnly(CbdcAuditDecision d) {
        jpaRepository.insertAuditDirect(
                d.auditId(),
                d.journeyCode().name(),
                d.decision(),
                d.reason(),
                d.agentId(),
                d.mandateId(),
                d.walletId(),
                d.traceparent(),
                d.occurredAt()
        );
    }

    @Override
    public void insertLedgerEntryAppendOnly(CbdcLedgerEntry e) {
        jpaRepository.insertLedgerEntryDirect(
                e.entryId(),
                e.executionId(),
                e.entryType().name(),
                e.walletId(),
                e.depositAccountId(),
                e.amountMinor(),
                e.currency(),
                e.balanceAfterMinor(),
                e.traceparent(),
                e.occurredAt(),
                e.transferId()
        );
    }

    @Override
    public void insertOutboxAppendOnly(CbdcOutboxEvent e) {
        jpaRepository.insertOutboxDirect(
                e.ceId(),
                e.topic(),
                e.ceType(),
                e.ceSpecversion(),
                e.ceSource(),
                e.ceTime(),
                e.traceparent(),
                e.mandateId(),
                e.payloadJson(),
                e.deliveryStatus().name()
        );
    }

    @Override
    public Optional<CbdcIndiaBridgeSettlement> findById(String settlementId) {
        return jpaRepository.findById(settlementId).map(CbdcIndiaBridgeSettlementEntity::toDomain);
    }

    @Override
    public Optional<CbdcIndiaBridgeSettlement> findByCorridorAndIdempotencyKey(
            String corridorId,
            String idempotencyKey
    ) {
        return jpaRepository.findByCorridorIdAndIdempotencyKey(corridorId, idempotencyKey)
                .map(CbdcIndiaBridgeSettlementEntity::toDomain);
    }

    @Override
    public List<CbdcIndiaBridgeSettlement> findPageByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        int bounded = Math.min(Math.max(limit, 1), 100);
        PageRequest page = PageRequest.of(0, bounded);
        List<CbdcIndiaBridgeSettlementEntity> rows =
                (cursorCreatedAt != null && cursorSettlementId != null && !cursorSettlementId.isBlank())
                        ? jpaRepository.findNextPageByCorridor(corridorId, cursorCreatedAt, cursorSettlementId, page)
                        : jpaRepository.findInitialPageByCorridor(corridorId, page);
        return rows.stream().map(CbdcIndiaBridgeSettlementEntity::toDomain).toList();
    }
}
