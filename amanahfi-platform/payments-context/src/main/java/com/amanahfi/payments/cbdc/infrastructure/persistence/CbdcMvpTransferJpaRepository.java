package com.amanahfi.payments.cbdc.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CbdcMvpTransferJpaRepository extends JpaRepository<CbdcMvpTransferJpaEntity, String> {

    @Query("select t from CbdcMvpTransferJpaEntity t where t.transferId = :id or t.idempotencyKey = :id")
    Optional<CbdcMvpTransferJpaEntity> findByIdOrIdempotencyKey(@Param("id") String identifier);
}
