package com.amanahfi.cbdc.journeys.rtgs.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
import com.amanahfi.cbdc.journeys.rtgs.domain.port.out.CbdcMontranRtgsInstructionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class JpaCbdcMontranRtgsInstructionAdapter implements CbdcMontranRtgsInstructionRepository {

    private final SpringDataCbdcMontranRtgsInstructionRepository jpaRepository;

    public JpaCbdcMontranRtgsInstructionAdapter(
            SpringDataCbdcMontranRtgsInstructionRepository jpaRepository
    ) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public CbdcRtgsInstruction save(CbdcRtgsInstruction instruction) {
        if (instruction.version() == null) {
            CbdcMontranRtgsInstructionEntity created =
                    jpaRepository.saveAndFlush(CbdcMontranRtgsInstructionEntity.fromDomain(instruction));
            return created.toDomain();
        }
        CbdcMontranRtgsInstructionEntity managed = jpaRepository.findById(instruction.instructionId())
                .orElseGet(() -> CbdcMontranRtgsInstructionEntity.fromDomain(instruction));
        managed.applyStateFromDomain(instruction);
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
    public Optional<CbdcRtgsInstruction> findById(String instructionId) {
        return jpaRepository.findById(instructionId).map(CbdcMontranRtgsInstructionEntity::toDomain);
    }

    @Override
    public Optional<CbdcRtgsInstruction> findByPlatformAndIdempotencyKey(
            String platformCode,
            String idempotencyKey
    ) {
        return jpaRepository.findByPlatformCodeAndIdempotencyKey(platformCode, idempotencyKey)
                .map(CbdcMontranRtgsInstructionEntity::toDomain);
    }

    @Override
    public List<CbdcRtgsInstruction> findPageByPlatform(
            String platformCode,
            Instant cursorCreatedAt,
            String cursorInstructionId,
            int limit
    ) {
        int bounded = Math.min(Math.max(limit, 1), 100);
        PageRequest page = PageRequest.of(0, bounded);
        List<CbdcMontranRtgsInstructionEntity> rows =
                (cursorCreatedAt != null && cursorInstructionId != null && !cursorInstructionId.isBlank())
                        ? jpaRepository.findNextPageByPlatform(platformCode, cursorCreatedAt, cursorInstructionId, page)
                        : jpaRepository.findInitialPageByPlatform(platformCode, page);
        return rows.stream().map(CbdcMontranRtgsInstructionEntity::toDomain).toList();
    }
}
