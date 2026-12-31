package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BureauCreditPort;
import com.bank.loan.domain.BureauProvider;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Deterministic dry-run adapter for KKB/Findeks credit bureau scoring without external credentials.
 */
@Component
public class DryRunBureauCreditAdapter implements BureauCreditPort {

    private static final int MIN_DRY_RUN_SCORE = 1100;
    private static final int SCORE_SPAN = 751; // deterministic 1100..1850 range within 1..1900 bounds

    private final boolean dryRunEnabled;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public DryRunBureauCreditAdapter(
            @Value("${lending.bureau.dry-run.enabled:true}") boolean dryRunEnabled) {
        this(dryRunEnabled, Clock.systemUTC());
    }

    DryRunBureauCreditAdapter(boolean dryRunEnabled, Clock clock) {
        this.dryRunEnabled = dryRunEnabled;
        this.clock = Objects.requireNonNull(clock, "Clock cannot be null");
    }

    @Override
    public BureauPullResult fetchScore(CustomerId customerId, BureauProvider provider, String consentReference) {
        if (!dryRunEnabled) {
            throw new IllegalStateException("External KKB/Findeks bureau adapter is not connected and dry-run is disabled");
        }
        Objects.requireNonNull(customerId, "CustomerId cannot be null");
        Objects.requireNonNull(provider, "BureauProvider cannot be null");
        if (consentReference == null || consentReference.isBlank()) {
            throw new IllegalArgumentException("Consent reference cannot be blank");
        }
        int seed = Objects.hash(customerId.getValue(), provider.name(), consentReference.trim());
        int score = MIN_DRY_RUN_SCORE + Math.floorMod(seed, SCORE_SPAN);
        return new BureauPullResult(provider, score, Instant.now(clock));
    }
}
