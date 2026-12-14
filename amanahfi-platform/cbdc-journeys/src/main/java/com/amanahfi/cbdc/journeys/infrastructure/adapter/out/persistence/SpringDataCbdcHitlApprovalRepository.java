package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SpringDataCbdcHitlApprovalRepository extends JpaRepository<CbdcHitlApprovalEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from CbdcHitlApprovalEntity h where h.challengeId = :challengeId")
    Optional<CbdcHitlApprovalEntity> findByIdForUpdate(@Param("challengeId") String challengeId);

    @Query("""
            select sum(case when h.status = com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval.Status.PENDING then 1 else 0 end),
                   sum(case when h.status = com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval.Status.APPROVED then 1 else 0 end)
            from CbdcHitlApprovalEntity h
            """)
    List<Object[]> summarizeApprovals();
}
