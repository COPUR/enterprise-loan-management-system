package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.AuditAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.OutboxAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIdempotencyRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIdempotencyRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcAuditDecisionRepository.AuditSummaryProjection;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcOutboxRepository.OutboxHealthProjection;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class JpaJourneySupportingAdapters implements
        CbdcAuditDecisionRepository,
        CbdcIdempotencyRepository,
        CbdcOutboxRepository {

    private final SpringDataCbdcAuditDecisionRepository auditJpa;
    private final SpringDataCbdcIdempotencyRepository idempotencyJpa;
    private final SpringDataCbdcOutboxRepository outboxJpa;

    @PersistenceContext
    private EntityManager entityManager;

    public JpaJourneySupportingAdapters(
            SpringDataCbdcAuditDecisionRepository auditJpa,
            SpringDataCbdcIdempotencyRepository idempotencyJpa,
            SpringDataCbdcOutboxRepository outboxJpa
    ) {
        this.auditJpa = auditJpa;
        this.idempotencyJpa = idempotencyJpa;
        this.outboxJpa = outboxJpa;
    }

    @Override
    public CbdcAuditDecision save(CbdcAuditDecision decision) {
        return auditJpa.save(CbdcAuditDecisionEntity.fromDomain(decision)).toDomain();
    }

    @Override
    public List<CbdcAuditDecision> findAllOrdered() {
        return auditJpa.findAllByOrderByOccurredAtAsc().stream()
                .map(CbdcAuditDecisionEntity::toDomain)
                .toList();
    }

    @Override
    public AuditAggregateRow summarizeDecisions() {
        AuditSummaryProjection row = auditJpa.summarizeDecisions();
        if (row == null) {
            return new AuditAggregateRow(0L, 0L, 0L);
        }
        return new AuditAggregateRow(
                JpaAggregateNumbers.toLong(row.getPvpSettlementCount()),
                JpaAggregateNumbers.toLong(row.getFreezeDecisionCount()),
                JpaAggregateNumbers.toLong(row.getRejectedDecisionCount())
        );
    }

    @Override
    public Optional<CbdcIdempotencyRecord> find(String operation, String idempotencyKey) {
        Optional<CbdcIdempotencyEntity> entity = idempotencyJpa.findById(
                CbdcIdempotencyEntity.compositeKey(operation, idempotencyKey));
        if (entity.isPresent() && entityManager != null) {
            entityManager.detach(entity.get());
        }
        return entity.map(CbdcIdempotencyEntity::toDomain);
    }

    @Override
    public void save(CbdcIdempotencyRecord record) {
        idempotencyJpa.save(CbdcIdempotencyEntity.fromDomain(record));
    }

    @Override
    public CbdcOutboxEvent save(CbdcOutboxEvent event) {
        return outboxJpa.save(CbdcOutboxEntity.fromDomain(event)).toDomain();
    }

    @Override
    public List<CbdcOutboxEvent> findPendingOrFailed() {
        return outboxJpa.findByDeliveryStatusInOrderByCeTimeAsc(
                        List.of(CbdcOutboxEvent.DeliveryStatus.PENDING, CbdcOutboxEvent.DeliveryStatus.FAILED))
                .stream()
                .map(CbdcOutboxEntity::toDomain)
                .toList();
    }

    @Override
    public List<CbdcOutboxEvent> findAll() {
        return outboxJpa.findAllByOrderByCeTimeAsc().stream()
                .map(CbdcOutboxEntity::toDomain)
                .toList();
    }

    @Override
    public void markDelivery(String ceId, CbdcOutboxEvent.DeliveryStatus status) {
        outboxJpa.findById(ceId).ifPresent(entity -> {
            entity.setDeliveryStatus(status);
            outboxJpa.save(entity);
        });
    }

    @Override
    public long countPendingOrFailed() {
        return outboxJpa.countByDeliveryStatusIn(
                List.of(CbdcOutboxEvent.DeliveryStatus.PENDING, CbdcOutboxEvent.DeliveryStatus.FAILED));
    }

    @Override
    public OutboxAggregateRow summarizeHealth() {
        OutboxHealthProjection row = outboxJpa.summarizeHealth(
                List.of(CbdcOutboxEvent.DeliveryStatus.PENDING, CbdcOutboxEvent.DeliveryStatus.FAILED),
                CbdcOutboxEvent.DeliveryStatus.PUBLISHED
        );
        if (row == null) {
            return new OutboxAggregateRow(0L, 0L);
        }
        return new OutboxAggregateRow(
                JpaAggregateNumbers.toLong(row.getPendingOrFailedCount()),
                JpaAggregateNumbers.toLong(row.getPublishedCount())
        );
    }
}
