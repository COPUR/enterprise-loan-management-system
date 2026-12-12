package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;

import java.util.Optional;

public interface CbdcMerchantQrCodeRepository {
    CbdcMerchantQrCode save(CbdcMerchantQrCode qrCode);
    Optional<CbdcMerchantQrCode> findById(String qrId);
    Optional<CbdcMerchantQrCode> findByIdForUpdate(String qrId);
}
