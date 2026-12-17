package com.bank.loan.application;

import com.bank.shared.kernel.domain.CustomerId;

/**
 * Outbound port checking active customer consent before external bureau credit scoring.
 */
public interface BureauConsentPort {

    boolean hasActiveConsent(CustomerId customerId, String consentReference);
}
