package com.bank.loan.application;

import com.bank.loan.application.dto.BureauScoreResponse;
import com.bank.loan.domain.BureauCreditAssessment;
import com.bank.loan.domain.BureauProvider;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Application service coordinating LN-10 consented KKB/Findeks credit bureau scoring.
 *
 * <p>Enforces fail-closed feature-flag kill switch, active consent verification prior to
 * bureau calls, durable scoped idempotency with transaction-rollback compensation, and bounded O(1) I/O.
 */
@Service
@Transactional
public class LoanBureauScoringService {

    private final LoanRepository loanRepository;
    private final BureauConsentPort consentPort;
    private final BureauCreditPort bureauCreditPort;
    private final BureauScoringIdempotencyStore idempotencyStore;

    private volatile boolean scoringEnabled = true;

    public LoanBureauScoringService(LoanRepository loanRepository,
                                    BureauConsentPort consentPort,
                                    BureauCreditPort bureauCreditPort) {
        this(loanRepository, consentPort, bureauCreditPort, new BoundedAtomicBureauIdempotencyStore());
    }

    @Autowired
    public LoanBureauScoringService(LoanRepository loanRepository,
                                    BureauConsentPort consentPort,
                                    BureauCreditPort bureauCreditPort,
                                    BureauScoringIdempotencyStore idempotencyStore) {
        this.loanRepository = Objects.requireNonNull(loanRepository, "LoanRepository cannot be null");
        this.consentPort = Objects.requireNonNull(consentPort, "BureauConsentPort cannot be null");
        this.bureauCreditPort = Objects.requireNonNull(bureauCreditPort, "BureauCreditPort cannot be null");
        this.idempotencyStore = Objects.requireNonNull(
            idempotencyStore, "BureauScoringIdempotencyStore cannot be null");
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

        Loan loan = loanRepository.findById(LoanId.of(normalizedLoanId))
            .orElseThrow(() -> LoanNotFoundException.withId(normalizedLoanId));

        String customerId = loan.getCustomerId().getValue();
        String scopedKey = customerId + ":" + normalizedLoanId + ":" + normalizedKey;
        String fingerprint = buildScoringFingerprint(customerId, normalizedLoanId, provider, normalizedConsent);

        BureauScoringIdempotencyStore.Reservation reservation =
            idempotencyStore.acquire(scopedKey, fingerprint);
        if (reservation.replay()) {
            return reservation.response();
        }

        registerRollbackCompensation(scopedKey, fingerprint);
        try {
            if (!consentPort.hasActiveConsent(loan.getCustomerId(), normalizedConsent)) {
                throw BureauConsentRequiredException.forCustomer(customerId, normalizedConsent);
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
            idempotencyStore.complete(scopedKey, fingerprint, response);
            return response;
        } catch (RuntimeException ex) {
            idempotencyStore.release(scopedKey, fingerprint);
            throw ex;
        }
    }

    private void registerRollbackCompensation(String scopedKey, String fingerprint) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    idempotencyStore.releaseRolledBack(scopedKey, fingerprint);
                }
            }
        });
    }

    private static String buildScoringFingerprint(String customerId,
                                                String loanId,
                                                BureauProvider provider,
                                                String consentReference) {
        String[] fields = {customerId, loanId, provider.name(), consentReference};
        StringBuilder canonical = new StringBuilder();
        for (String field : fields) {
            canonical.append(field.length()).append(':').append(field).append(';');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be blank");
        }
        return value.trim();
    }
}
