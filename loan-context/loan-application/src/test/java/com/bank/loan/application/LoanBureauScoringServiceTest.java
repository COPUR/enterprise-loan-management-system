package com.bank.loan.application;

import com.bank.loan.application.dto.BureauScoreResponse;
import com.bank.loan.domain.BureauProvider;
import com.bank.loan.domain.BureauRiskTier;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanTerm;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanBureauScoringServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private BureauConsentPort consentPort;

    @Mock
    private BureauCreditPort bureauCreditPort;

    private LoanBureauScoringService service;

    @BeforeEach
    void setUp() {
        service = new LoanBureauScoringService(loanRepository, consentPort, bureauCreditPort);
    }

    @Test
    void scoreLoanShouldCheckConsentPullBureauPersistAndBeIdempotent() {
        Loan loan = Loan.create(
            LoanId.of("LOAN-LN10-APP-01"),
            CustomerId.of("CUST-LN10-APP-01"),
            Money.aed(new BigDecimal("30000.00")),
            InterestRate.of(new BigDecimal("6.2")),
            LoanTerm.ofMonths(24)
        );
        Instant scoredAt = Instant.parse("2026-12-16T07:05:00Z");
        when(loanRepository.findById(LoanId.of("LOAN-LN10-APP-01"))).thenReturn(Optional.of(loan));
        when(consentPort.hasActiveConsent(CustomerId.of("CUST-LN10-APP-01"), "CONSENT-APP-01"))
            .thenReturn(true);
        when(bureauCreditPort.fetchScore(CustomerId.of("CUST-LN10-APP-01"), BureauProvider.FINDEKS, "CONSENT-APP-01"))
            .thenReturn(new BureauCreditPort.BureauPullResult(BureauProvider.FINDEKS, 1580, scoredAt));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        BureauScoreResponse first = service.scoreLoan(
            "LOAN-LN10-APP-01",
            BureauProvider.FINDEKS,
            "CONSENT-APP-01",
            "idem-ln10-001"
        );
        BureauScoreResponse replay = service.scoreLoan(
            "LOAN-LN10-APP-01",
            BureauProvider.FINDEKS,
            "CONSENT-APP-01",
            "idem-ln10-001"
        );

        assertThat(first.loanId()).isEqualTo("LOAN-LN10-APP-01");
        assertThat(first.customerId()).isEqualTo("CUST-LN10-APP-01");
        assertThat(first.bureauProvider()).isEqualTo("FINDEKS");
        assertThat(first.consentReference()).isEqualTo("CONSENT-APP-01");
        assertThat(first.score()).isEqualTo(1580);
        assertThat(first.riskTier()).isEqualTo(BureauRiskTier.EXCELLENT.name());
        assertThat(replay).isEqualTo(first);

        verify(bureauCreditPort, times(1))
            .fetchScore(CustomerId.of("CUST-LN10-APP-01"), BureauProvider.FINDEKS, "CONSENT-APP-01");
        verify(loanRepository, times(1)).save(loan);

        assertThatThrownBy(() -> service.scoreLoan(
            "LOAN-LN10-APP-01",
            BureauProvider.KKB,
            "CONSENT-APP-01",
            "idem-ln10-001"
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Idempotency-Key");
    }

    @Test
    void scoreLoanShouldFailClosedWithoutCallingBureauWhenConsentAbsentOrFeatureDisabled() {
        Loan loan = Loan.create(
            LoanId.of("LOAN-LN10-APP-02"),
            CustomerId.of("CUST-LN10-APP-02"),
            Money.aed(new BigDecimal("18000.00")),
            InterestRate.of(new BigDecimal("7.1")),
            LoanTerm.ofMonths(12)
        );
        when(loanRepository.findById(LoanId.of("LOAN-LN10-APP-02"))).thenReturn(Optional.of(loan));
        when(consentPort.hasActiveConsent(CustomerId.of("CUST-LN10-APP-02"), "CONSENT-DENIED"))
            .thenReturn(false);

        assertThatThrownBy(() -> service.scoreLoan(
            "LOAN-LN10-APP-02",
            BureauProvider.KKB,
            "CONSENT-DENIED",
            "idem-ln10-002"
        ))
            .isInstanceOf(BureauConsentRequiredException.class)
            .hasMessageContaining("consent");

        verifyNoInteractions(bureauCreditPort);
        verify(loanRepository, never()).save(any());

        service.setScoringEnabled(false);
        assertThat(service.isScoringEnabled()).isFalse();
        assertThatThrownBy(() -> service.scoreLoan(
            "LOAN-LN10-APP-02",
            BureauProvider.KKB,
            "CONSENT-DENIED",
            "idem-ln10-003"
        ))
            .isInstanceOf(BureauScoringDisabledException.class);
        verifyNoInteractions(bureauCreditPort);
    }

    @Test
    void scoreLoanShouldRejectUnknownLoanBlankInputsAndMismatchedBureauResponseWithBoundedIo() {
        assertThat(service.isScoringEnabled()).isTrue();
        assertThatThrownBy(() -> service.scoreLoan("   ", BureauProvider.KKB, "CONSENT-1", "idem-1"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.scoreLoan("LOAN-1", BureauProvider.KKB, "  ", "idem-1"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.scoreLoan("LOAN-1", BureauProvider.KKB, "CONSENT-1", ""))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(loanRepository, consentPort, bureauCreditPort);

        when(loanRepository.findById(LoanId.of("LOAN-MISSING"))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.scoreLoan("LOAN-MISSING", BureauProvider.KKB, "CONSENT-1", "idem-miss"))
            .isInstanceOf(LoanNotFoundException.class);
        verifyNoInteractions(consentPort, bureauCreditPort);

        Loan loan = Loan.create(
            LoanId.of("LOAN-LN10-APP-03"),
            CustomerId.of("CUST-LN10-APP-03"),
            Money.aed(new BigDecimal("22000.00")),
            InterestRate.of(new BigDecimal("6.8")),
            LoanTerm.ofMonths(18)
        );
        when(loanRepository.findById(LoanId.of("LOAN-LN10-APP-03"))).thenReturn(Optional.of(loan));
        when(consentPort.hasActiveConsent(CustomerId.of("CUST-LN10-APP-03"), "CONSENT-APP-03"))
            .thenReturn(true);
        when(bureauCreditPort.fetchScore(CustomerId.of("CUST-LN10-APP-03"), BureauProvider.KKB, "CONSENT-APP-03"))
            .thenReturn(new BureauCreditPort.BureauPullResult(
                BureauProvider.FINDEKS, 1300, Instant.parse("2026-12-16T07:10:00Z")));

        assertThatThrownBy(() -> service.scoreLoan(
            "LOAN-LN10-APP-03", BureauProvider.KKB, "CONSENT-APP-03", "idem-mismatch"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("mismatched");
        verify(loanRepository, never()).save(any());
    }

    @Test
    void scoreLoanShouldEvictIdempotencyOnTransactionRollbackScopeByLoanAndUseSha256Fingerprint() {
        BoundedAtomicBureauIdempotencyStore store = new BoundedAtomicBureauIdempotencyStore();
        LoanBureauScoringService durableService =
            new LoanBureauScoringService(loanRepository, consentPort, bureauCreditPort, store);

        Loan loan1 = Loan.create(
            LoanId.of("LOAN-RB-1"),
            CustomerId.of("CUST-RB-1"),
            Money.aed(new BigDecimal("15000.00")),
            InterestRate.of(new BigDecimal("6.5")),
            LoanTerm.ofMonths(12)
        );
        Loan loan2 = Loan.create(
            LoanId.of("LOAN-RB-2"),
            CustomerId.of("CUST-RB-2"),
            Money.aed(new BigDecimal("18000.00")),
            InterestRate.of(new BigDecimal("6.5")),
            LoanTerm.ofMonths(12)
        );
        Instant t1 = Instant.parse("2026-12-17T08:00:00Z");
        Instant t2 = Instant.parse("2026-12-17T08:01:00Z");

        when(loanRepository.findById(LoanId.of("LOAN-RB-1"))).thenReturn(Optional.of(loan1));
        when(loanRepository.findById(LoanId.of("LOAN-RB-2"))).thenReturn(Optional.of(loan2));
        when(consentPort.hasActiveConsent(CustomerId.of("CUST-RB-1"), "CONSENT|A")).thenReturn(true);
        when(consentPort.hasActiveConsent(CustomerId.of("CUST-RB-2"), "CONSENT|B")).thenReturn(true);
        when(bureauCreditPort.fetchScore(CustomerId.of("CUST-RB-1"), BureauProvider.KKB, "CONSENT|A"))
            .thenReturn(new BureauCreditPort.BureauPullResult(BureauProvider.KKB, 1200, t1))
            .thenReturn(new BureauCreditPort.BureauPullResult(BureauProvider.KKB, 1350, t2));
        when(bureauCreditPort.fetchScore(CustomerId.of("CUST-RB-2"), BureauProvider.FINDEKS, "CONSENT|B"))
            .thenReturn(new BureauCreditPort.BureauPullResult(BureauProvider.FINDEKS, 1600, t2));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1) Rollback compensation must evict cached entry so retry re-executes rather than replaying stale score
        TransactionSynchronizationManager.initSynchronization();
        try {
            BureauScoreResponse rolledBack = durableService.scoreLoan(
                "LOAN-RB-1", BureauProvider.KKB, "CONSENT|A", "idem-shared-key");
            assertThat(rolledBack.score()).isEqualTo(1200);
            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        BureauScoreResponse retried = durableService.scoreLoan(
            "LOAN-RB-1", BureauProvider.KKB, "CONSENT|A", "idem-shared-key");
        assertThat(retried.score()).isEqualTo(1350);
        verify(bureauCreditPort, times(2)).fetchScore(CustomerId.of("CUST-RB-1"), BureauProvider.KKB, "CONSENT|A");

        // 2) Same raw Idempotency-Key on a different loanId must be isolated (loan-scoped key)
        BureauScoreResponse loan2Result = durableService.scoreLoan(
            "LOAN-RB-2", BureauProvider.FINDEKS, "CONSENT|B", "idem-shared-key");
        assertThat(loan2Result.loanId()).isEqualTo("LOAN-RB-2");
        assertThat(loan2Result.score()).isEqualTo(1600);

        // 3) Scoped entry in store must use customer:loan:key or loan:key and 64-char SHA-256 fingerprint
        assertThat(store.recordedScopedKeys()).contains("CUST-RB-1:LOAN-RB-1:idem-shared-key");
        assertThat(store.recordedFingerprintFor("CUST-RB-1:LOAN-RB-1:idem-shared-key"))
            .matches("^[0-9a-f]{64}$");
    }
}
