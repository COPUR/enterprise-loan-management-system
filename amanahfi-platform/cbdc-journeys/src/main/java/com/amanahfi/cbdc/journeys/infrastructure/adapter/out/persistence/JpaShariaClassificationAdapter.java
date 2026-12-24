package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaMerchantClassification;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcShariaClassificationRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaShariaClassificationAdapter implements CbdcShariaClassificationRepository {

    private final SpringDataCbdcShariaClassificationRepository jpa;

    public JpaShariaClassificationAdapter(SpringDataCbdcShariaClassificationRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public CbdcShariaMerchantClassification save(CbdcShariaMerchantClassification classification) {
        return jpa.saveAndFlush(CbdcShariaMerchantClassificationEntity.fromDomain(classification)).toDomain();
    }

    @Override
    public Optional<CbdcShariaMerchantClassification> findByWalletId(String walletId) {
        return jpa.findById(walletId).map(CbdcShariaMerchantClassificationEntity::toDomain);
    }
}
