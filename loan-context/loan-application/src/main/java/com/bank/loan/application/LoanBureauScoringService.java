package com.bank.loan.application;

import com.bank.loan.application.dto.BureauScoreResponse;
import com.bank.loan.domain.BureauCreditAssessment;
import com.bank.loan.domain.BureauProvider;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Application service coordinating LN-10 consented KKB/Findeks credit bureau scoring.
 *
 * <p>Enforces fail-closed feature-flag kill switch, active consent verification prior to
 * bureau calls, bounded O(1) I/O per invocation, and idempotency-key conflict protection.
 */
@Service
@Transactional
public class LoanBureauScoringService {

    private static final int MAX_IDEMPOTENCY_ENTRIES = 10_000;
    private static final int LOCK_STRIPE_COUNT = 64;

    private final LoanRepository loanRepository;
    private final BureauConsentPort consentPort;
    private final BureauCreditPort bureauCreditPort;
    private final Object[] idempotencyLocks = createStripes();
    private final Map<String, IdempotentScoreEntry> idempotencyStore =
        Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, IdempotentScoreEntry> eldest) {
                return size() > MAX_IDEMPOTENCY_ENTRIES;
            }
        });

    private volatile boolean scoringEnabled = true;

    public LoanBureauScoringService(LoanRepository loanRepository,
                                    BureauConsentPort consentPort,
                                    BureauCreditPort bureauCreditPort) {
        this.loanRepository = Objects.requireNonNull(loanRepository, "LoanRepository cannot be null");
        this.consentPort = Objects.requireNonNull(consentPort, "BureauConsentPort cannot be null");
        this.bureauCreditPort = Objects.requireNonNull(bureauCreditPort, "BureauCreditPort cannot be null");
    }

    @Value("${lending.bureau.scoring.enabled:true}")
    public void setScoringEnabled(boolean scoringEnabled) {
        this.scoringEnabled = scoringEnabled;
    }

    public boolean isScoringEnabled() {
        return scoringEnabled;
    }

    /**
     * Pulls and persists a consented KKB/Findeks bureau credit assessment idempotently.
     */
    public BureauScoreResponse scoreLoan(String loanId,
                                         BureauProvider provider,
                                         String consentReference,
                                         String idempotencyKey) {
        if (!scoringEnabled) {
            throw BureauScoringDisabledException.killSwitchEngaged();
        }
        String normalizedLoanId = requireNonBlank(loanId, "loanId");
        Objects.requireNonNull(provider, "Bureau provider cannot be null");
        String normalizedConsent = requireNonBlank(consentReference, "consentReference");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key");
        String fingerprint = normalizedLoanId + "|" + provider.name() + "|" + normalizedConsent;

        synchronized (stripeFor(normalizedKey)) {
            IdempotentScoreEntry existing = idempotencyStore.get(normalizedKey);
            if (existing != null) {
                if (!existing.requestFingerprint().equals(fingerprint)) {
                    throw new IllegalStateException(
                        "Idempotency-Key '" + normalizedKey + "' was already bound to a different bureau scoring request");
                }
                return existing.response();
            }

            Loan loan = loanRepository.findById(LoanId.of(normalizedLoanId))
                .orElseThrow(() -> LoanNotFoundException.withId(normalizedLoanId));

            if (!consentPort.hasActiveConsent(loan.getCustomerId(), normalizedConsent)) {
                throw BureauConsentRequiredException.forCustomer(
                    loan.getCustomerId().getValue(), normalizedConsent);
            }

            BureauCreditPort.BureauPullResult pull =
                bureauCreditPort.fetchScore(loan.getCustomerId(), provider, normalizedConsent);
            if (pull == null || pull.provider() != provider) {
                throw new IllegalStateException(
                    "Bureau adapter returned null or mismatched provider response for " + provider);
            }

            BureauCreditAssessment assessment = loan.recordBureauCreditScore(
                provider,
                normalizedConsent,
                true,
                pull.score(),
                pull.scoredAt()
            );
            Loan savedLoan = loanRepository.save(loan);
            BureauScoreResponse response = BureauScoreResponse.from(savedLoan, assessment);
            idempotencyStore.put(normalizedKey, new IdempotentScoreEntry(fingerprint, response));
            return response;
        }
    }

    private Object stripeFor(String key) {
        return idempotencyLocks[Math.floorMod(key.hashCode(), LOCK_STRIPE_COUNT)];
    }

    private static Object[] createStripes() {
        Object[] stripes = new Object[LOCK_STRIPE_COUNT];
        for (int i = 0; i < LOCK_STRIPE_COUNT; i++) {
            stripes[i] = new Object();
        }
        return stripes;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be blank");
        }
        return value.trim();
    }

    private record IdempotentScoreEntry(String requestFingerprint, BureauScoreResponse response) {}
}
