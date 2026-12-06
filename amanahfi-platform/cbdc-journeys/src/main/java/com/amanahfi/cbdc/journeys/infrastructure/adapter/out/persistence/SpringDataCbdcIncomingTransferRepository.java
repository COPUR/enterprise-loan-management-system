package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataCbdcIncomingTransferRepository extends JpaRepository<CbdcIncomingTransferEntity, String> {
}
