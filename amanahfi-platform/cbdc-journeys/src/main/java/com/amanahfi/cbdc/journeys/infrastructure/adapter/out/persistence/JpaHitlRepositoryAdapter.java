package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.HitlAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcHitlApprovalRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcHitlApprovalRepository.HitlSummaryProjection;
import org.springframework.stereotype.Component;
import java.util.Optional;

@Component
public class JpaHitlRepositoryAdapter implements CbdcHitlApprovalRepository {
    private final SpringDataCbdcHitlApprovalRepository jpa;
    public JpaHitlRepositoryAdapter(SpringDataCbdcHitlApprovalRepository jpa) { this.jpa = jpa; }
    @Override public CbdcHitlApproval save(CbdcHitlApproval a) { return jpa.save(CbdcHitlApprovalEntity.fromDomain(a)).toDomain(); }
    @Override public Optional<CbdcHitlApproval> findByIdForUpdate(String id) { return jpa.findByIdForUpdate(id).map(CbdcHitlApprovalEntity::toDomain); }

    @Override
    public HitlAggregateRow summarizeApprovals() {
        HitlSummaryProjection row = jpa.summarizeApprovals();
        if (row == null) {
            return new HitlAggregateRow(0L, 0L);
        }
        return new HitlAggregateRow(
                JpaAggregateNumbers.toLong(row.getPendingHitlCount()),
                JpaAggregateNumbers.toLong(row.getApprovedHitlCount())
        );
    }
}
