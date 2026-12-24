package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataCbdcShariaClassificationRepository
        extends JpaRepository<CbdcShariaMerchantClassificationEntity, String> {
}
