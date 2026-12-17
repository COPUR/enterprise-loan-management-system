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
}
