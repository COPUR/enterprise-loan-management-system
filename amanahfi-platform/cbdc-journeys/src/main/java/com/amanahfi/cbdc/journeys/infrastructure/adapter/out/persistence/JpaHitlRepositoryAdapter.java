package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.HitlAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcHitlApprovalRepository;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Optional;

@Component
public class JpaHitlRepositoryAdapter implements CbdcHitlApprovalRepository {
    private final SpringDataCbdcHitlApprovalRepository jpa;
    public JpaHitlRepositoryAdapter(SpringDataCbdcHitlApprovalRepository jpa) { this.jpa = jpa; }
    @Override public CbdcHitlApproval save(CbdcHitlApproval a) { return jpa.save(CbdcHitlApprovalEntity.fromDomain(a)).toDomain(); }
    @Override public Optional<CbdcHitlApproval> findByIdForUpdate(String id) { return jpa.findByIdForUpdate(id).map(CbdcHitlApprovalEntity::toDomain); }

    @Override
    public HitlAggregateRow summarizeApprovals() {
        List<Object[]> rows = jpa.summarizeApprovals();
        if (rows.isEmpty()) {
            return new HitlAggregateRow(0L, 0L);
        }
        Object[] row = rows.get(0);
        return new HitlAggregateRow(
                CbdcDashboardSummary.toLong(row[0]),
                CbdcDashboardSummary.toLong(row[1])
        );
    }
}
