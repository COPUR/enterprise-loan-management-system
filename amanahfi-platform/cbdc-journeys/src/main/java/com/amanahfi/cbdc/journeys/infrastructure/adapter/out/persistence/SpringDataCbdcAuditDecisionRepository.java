package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SpringDataCbdcAuditDecisionRepository extends JpaRepository<CbdcAuditDecisionEntity, String> {
    List<CbdcAuditDecisionEntity> findAllByOrderByOccurredAtAsc();
}
