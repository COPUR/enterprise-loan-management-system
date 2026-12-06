package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcHitlApprovalRepository extends JpaRepository<CbdcHitlApprovalEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from CbdcHitlApprovalEntity h where h.challengeId = :challengeId")
    Optional<CbdcHitlApprovalEntity> findByIdForUpdate(@Param("challengeId") String challengeId);
}
