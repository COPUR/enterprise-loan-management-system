package com.amanahfi.payments.cbdc.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CbdcMvpEventJpaRepository extends JpaRepository<CbdcMvpEventJpaEntity, String> {

    List<CbdcMvpEventJpaEntity> findByAggregateIdOrderByOccurredAtAsc(String aggregateId);
}
