package com.bank.loan.application;

import com.bank.loan.domain.BureauProvider;
import com.bank.shared.kernel.domain.CustomerId;

import java.time.Instant;
import java.util.Objects;

/**
 * Outbound port pulling KKB/Findeks credit scores from the external bureau or dry-run adapter.
 */
public interface BureauCreditPort {

    BureauPullResult fetchScore(CustomerId customerId, BureauProvider provider, String consentReference);

    record BureauPullResult(
        BureauProvider provider,
        int score,
        Instant scoredAt
    ) {
        public BureauPullResult {
            Objects.requireNonNull(provider, "Bureau provider cannot be null");
            Objects.requireNonNull(scoredAt, "Scored timestamp cannot be null");
        }
    }
}
