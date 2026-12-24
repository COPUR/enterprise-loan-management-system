package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcProgrammableEscrowRepository extends JpaRepository<CbdcProgrammableEscrowEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from CbdcProgrammableEscrowEntity e where e.escrowId = :escrowId")
    Optional<CbdcProgrammableEscrowEntity> findByEscrowIdForUpdate(@Param("escrowId") String escrowId);
}
