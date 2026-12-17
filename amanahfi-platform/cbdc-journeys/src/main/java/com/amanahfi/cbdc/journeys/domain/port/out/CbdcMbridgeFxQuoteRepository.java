package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuote;

import java.util.Optional;

public interface CbdcMbridgeFxQuoteRepository {
    CbdcMbridgeFxQuote save(CbdcMbridgeFxQuote quote);
    Optional<CbdcMbridgeFxQuote> findById(String quoteId);
    Optional<CbdcMbridgeFxQuote> findByIdForUpdate(String quoteId);
}
