package com.amanahfi.cbdc.journeys.timeout.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState;
import com.amanahfi.cbdc.journeys.timeout.domain.port.out.CbdcEscrowSettlementRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class JpaCbdcEscrowSettlementAdapter implements CbdcEscrowSettlementRepository {

    private final SpringDataCbdcEscrowSettlementRepository jpaRepository;

    public JpaCbdcEscrowSettlementAdapter(SpringDataCbdcEscrowSettlementRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public CbdcEscrowSettlement save(CbdcEscrowSettlement settlement) {
        if (settlement.version() == null) {
            return jpaRepository.saveAndFlush(CbdcEscrowSettlementEntity.fromDomain(settlement)).toDomain();
        }
        CbdcEscrowSettlementEntity managed = jpaRepository.findById(settlement.settlementId())
                .orElseGet(() -> CbdcEscrowSettlementEntity.fromDomain(settlement));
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
    public Optional<CbdcEscrowSettlement> findById(String settlementId) {
        return jpaRepository.findById(settlementId).map(CbdcEscrowSettlementEntity::toDomain);
    }

    @Override
    public Optional<CbdcEscrowSettlement> findBySourceWalletAndIdempotencyKey(
            String sourceWalletId,
            String idempotencyKey
    ) {
        return jpaRepository.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey)
                .map(CbdcEscrowSettlementEntity::toDomain);
    }

    @Override
    public List<CbdcEscrowSettlement> findExpiredBooked(Instant now, int limit) {
        int bounded = Math.min(Math.max(limit, 1), 100);
        return jpaRepository.findExpiredByState(CbdcEscrowSettlementState.BOOKED, now, PageRequest.of(0, bounded))
                .stream()
                .map(CbdcEscrowSettlementEntity::toDomain)
                .toList();
    }

    @Override
    public List<CbdcEscrowSettlement> findRecentPage(
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        int bounded = Math.min(Math.max(limit, 1), 100);
        PageRequest page = PageRequest.of(0, bounded);
        List<CbdcEscrowSettlementEntity> rows =
                (cursorCreatedAt != null && cursorSettlementId != null && !cursorSettlementId.isBlank())
                        ? jpaRepository.findNextPage(cursorCreatedAt, cursorSettlementId, page)
                        : jpaRepository.findInitialPage(page);
        return rows.stream().map(CbdcEscrowSettlementEntity::toDomain).toList();
    }
}
