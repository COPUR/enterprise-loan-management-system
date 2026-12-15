package com.bank.loan.application;

import com.bank.loan.application.dto.CheckoutLoanRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanCheckoutServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    private BoundedAtomicCheckoutIdempotencyStore idempotencyStore;
    private LoanManagementService loanService;

    @BeforeEach
    void setUp() {
        idempotencyStore = new BoundedAtomicCheckoutIdempotencyStore(100, Duration.ofHours(1));
        loanService = new LoanManagementService(loanRepository, customerCreditService, idempotencyStore);
    }

    @Test
    void originateCheckoutLoanShouldBeIdempotentRejectConflictAndAvoidDoubleReservationOnDisburse() {
        CheckoutLoanRequest request = new CheckoutLoanRequest(
            "CUST-CK-001",
            new BigDecimal("4800.00"),
            "AED",
            new BigDecimal("10.50"),
            24,
            "MERCHANT-01",
            "ORD-991",
            "LENDER-A"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-001"), Money.aed(new BigDecimal("4800.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-001"), Money.aed(new BigDecimal("4800.00"))))
            .thenReturn(true);

        final Loan[] savedRef = new Loan[1];
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> {
            savedRef[0] = inv.getArgument(0);
            return savedRef[0];
        });
        when(loanRepository.findById(any(LoanId.class))).thenAnswer(inv -> Optional.ofNullable(savedRef[0]));

        LoanResponse first = loanService.originateCheckoutLoan(request, "idem-ck-001");
        LoanResponse replay = loanService.originateCheckoutLoan(request, "idem-ck-001");

        assertThat(replay).isEqualTo(first);
        assertThat(first.termInMonths()).isEqualTo(24);
        assertThat(first.status()).isEqualTo("CREATED");

        // Subsequent approve + disburse must NOT double-reserve credit
        loanService.approveLoan(first.loanId());
        loanService.disburseLoan(first.loanId());
        verify(customerCreditService, times(1))
            .reserveCredit(CustomerId.of("CUST-CK-001"), Money.aed(new BigDecimal("4800.00")));

        CheckoutLoanRequest conflicting = new CheckoutLoanRequest(
            "CUST-CK-001",
            new BigDecimal("9600.00"),
            "AED",
            new BigDecimal("10.50"),
            24,
            "MERCHANT-01",
            "ORD-991",
            "LENDER-A"
        );
        assertThatThrownBy(() -> loanService.originateCheckoutLoan(conflicting, "idem-ck-001"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Idempotency-Key");
    }

    @Test
    void originateCheckoutLoanShouldReleaseIdempotencyOnFailureRespectKillSwitchAndRejectConcurrentInProgress() {
        CheckoutLoanRequest request = new CheckoutLoanRequest(
            "CUST-CK-002",
            new BigDecimal("15000.00"),
            "AED",
            new BigDecimal("10.50"),
            12,
            "MERCHANT-02",
            "ORD-992",
            "LENDER-B"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-002"), Money.aed(new BigDecimal("15000.00"))))
            .thenReturn(false);
        when(customerCreditService.getAvailableCredit(CustomerId.of("CUST-CK-002")))
            .thenReturn(Money.aed(new BigDecimal("1000.00")));

        // Fails on insufficient credit and releases reservation so a subsequent retry can proceed
        assertThatThrownBy(() -> loanService.originateCheckoutLoan(request, "idem-ck-002"))
            .isInstanceOf(InsufficientCreditException.class);
        assertThatThrownBy(() -> loanService.originateCheckoutLoan(request, " "))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Idempotency-Key");

        // Simulate concurrent IN_PROGRESS key
        idempotencyStore.acquire("CUST-CK-002:idem-ck-inflight", "fp-1");
        assertThatThrownBy(() -> idempotencyStore.acquire("CUST-CK-002:idem-ck-inflight", "fp-1"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");
        idempotencyStore.release("CUST-CK-002:idem-ck-inflight", "fp-1");

        // Feature-flag kill switch disabled throws CheckoutFeatureDisabledException
        LoanManagementService disabledService = new LoanManagementService(
            loanRepository, customerCreditService, idempotencyStore);
        disabledService.setCheckoutEnabled(false);
        assertThatThrownBy(() -> disabledService.originateCheckoutLoan(request, "idem-ck-disabled"))
            .isInstanceOf(CheckoutFeatureDisabledException.class)
            .hasMessageContaining("disabled");

        verify(loanRepository, never()).save(any());

        // Compensating releaseCredit when loanRepository.save fails after reserveCredit
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-002"), Money.aed(new BigDecimal("15000.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-002"), Money.aed(new BigDecimal("15000.00"))))
            .thenReturn(true);
        when(loanRepository.save(any(Loan.class))).thenThrow(new IllegalStateException("DB write failed"));
        assertThatThrownBy(() -> loanService.originateCheckoutLoan(request, "idem-ck-save-fail"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("DB write failed");
        verify(customerCreditService).releaseCredit(CustomerId.of("CUST-CK-002"), Money.aed(new BigDecimal("15000.00")));
    }

    @Test
    void rejectAndCancelShouldReleaseReservedCreditWhenCheckoutLoanIsRejectedOrCancelled() {
        CheckoutLoanRequest request = new CheckoutLoanRequest(
            "CUST-CK-003",
            new BigDecimal("3000.00"),
            "AED",
            new BigDecimal("9.00"),
            12,
            "MERCHANT-03",
            "ORD-993",
            "LENDER-C"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-003"), Money.aed(new BigDecimal("3000.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-003"), Money.aed(new BigDecimal("3000.00"))))
            .thenReturn(true);
        final Loan[] stored = new Loan[1];
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> {
            stored[0] = inv.getArgument(0);
            return stored[0];
        });
        when(loanRepository.findById(any(LoanId.class))).thenAnswer(inv -> Optional.ofNullable(stored[0]));

        LoanResponse created = loanService.originateCheckoutLoan(request, "idem-ck-cancel");
        assertThat(stored[0].isCreditReserved()).isTrue();

        loanService.cancelLoan(created.loanId(), "Shopper cancelled checkout");
        assertThat(stored[0].isCreditReserved()).isFalse();
        verify(customerCreditService, times(1))
            .releaseCredit(CustomerId.of("CUST-CK-003"), Money.aed(new BigDecimal("3000.00")));

        LoanResponse second = loanService.originateCheckoutLoan(request, "idem-ck-reject");
        assertThat(stored[0].isCreditReserved()).isTrue();
        loanService.rejectLoan(second.loanId(), "Policy decline");
        assertThat(stored[0].isCreditReserved()).isFalse();
        verify(customerCreditService, times(2))
            .releaseCredit(CustomerId.of("CUST-CK-003"), Money.aed(new BigDecimal("3000.00")));
    }

    @Test
    void cancelAndRejectShouldDeferCreditReleaseUntilSaveAndCommitSucceed() {
        CheckoutLoanRequest request = new CheckoutLoanRequest(
            "CUST-CK-004",
            new BigDecimal("4200.00"),
            "AED",
            new BigDecimal("9.50"),
            12,
            "MERCHANT-04",
            "ORD-994",
            "LENDER-D"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00"))))
            .thenReturn(true);
        final Loan[] stored = new Loan[1];
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> {
            stored[0] = inv.getArgument(0);
            return stored[0];
        });
        when(loanRepository.findById(any(LoanId.class))).thenAnswer(inv -> Optional.ofNullable(stored[0]));

        LoanResponse loanToSaveFail = loanService.originateCheckoutLoan(request, "idem-ck-savefail-cancel");
        when(loanRepository.save(any(Loan.class))).thenThrow(new IllegalStateException("Save aborted"));
        assertThatThrownBy(() -> loanService.cancelLoan(loanToSaveFail.loanId(), "DB error"))
            .isInstanceOf(IllegalStateException.class);
        verify(customerCreditService, never())
            .releaseCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00")));

        // Active Spring transaction synchronization: defer until afterCommit
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> {
            stored[0] = inv.getArgument(0);
            return stored[0];
        });
        LoanResponse loanToCancel = loanService.originateCheckoutLoan(request, "idem-ck-sync-cancel");
        TransactionSynchronizationManager.initSynchronization();
        try {
            loanService.cancelLoan(loanToCancel.loanId(), "Cancelled in tx");
            verify(customerCreditService, never())
                .releaseCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00")));

            List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
            for (TransactionSynchronization sync : syncs) {
                sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            verify(customerCreditService, never())
                .releaseCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00")));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        LoanResponse loanToReject = loanService.originateCheckoutLoan(request, "idem-ck-sync-reject");
        TransactionSynchronizationManager.initSynchronization();
        try {
            loanService.rejectLoan(loanToReject.loanId(), "Rejected in tx");
            verify(customerCreditService, never())
                .releaseCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00")));

            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCommit();
                sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            }
            verify(customerCreditService, times(1))
                .releaseCredit(CustomerId.of("CUST-CK-004"), Money.aed(new BigDecimal("4200.00")));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void originateCheckoutLoanShouldCompensateReservationWhenTransactionRollsBackAtCommit() {
        CheckoutLoanRequest request = new CheckoutLoanRequest(
            "CUST-CK-005",
            new BigDecimal("5100.00"),
            "AED",
            new BigDecimal("10.00"),
            18,
            "MERCHANT-05",
            "ORD-995",
            "LENDER-E"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-005"), Money.aed(new BigDecimal("5100.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-005"), Money.aed(new BigDecimal("5100.00"))))
            .thenReturn(true);
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        TransactionSynchronizationManager.initSynchronization();
        try {
            loanService.originateCheckoutLoan(request, "idem-ck-rollback-commit");
            verify(customerCreditService, never())
                .releaseCredit(CustomerId.of("CUST-CK-005"), Money.aed(new BigDecimal("5100.00")));

            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            verify(customerCreditService, times(1))
                .releaseCredit(CustomerId.of("CUST-CK-005"), Money.aed(new BigDecimal("5100.00")));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        // Retrying the same key after commit rollback succeeds cleanly instead of replaying rolled-back loan
        LoanResponse retry = loanService.originateCheckoutLoan(request, "idem-ck-rollback-commit");
        assertThat(retry.status()).isEqualTo("CREATED");
        verify(customerCreditService, times(2))
            .reserveCredit(CustomerId.of("CUST-CK-005"), Money.aed(new BigDecimal("5100.00")));
    }

    @Test
    void originateCheckoutLoanShouldNotCollideOnMetadataContainingPipeDelimiters() {
        CheckoutLoanRequest first = new CheckoutLoanRequest(
            "CUST-CK-006",
            new BigDecimal("6000.00"),
            "AED",
            new BigDecimal("8.50"),
            12,
            "M|O",
            "R",
            "LENDER-F"
        );
        CheckoutLoanRequest distinctWithSamePipeJoin = new CheckoutLoanRequest(
            "CUST-CK-006",
            new BigDecimal("6000.00"),
            "AED",
            new BigDecimal("8.50"),
            12,
            "M",
            "O|R",
            "LENDER-F"
        );
        when(customerCreditService.hasAvailableCredit(CustomerId.of("CUST-CK-006"), Money.aed(new BigDecimal("6000.00"))))
            .thenReturn(true);
        when(customerCreditService.reserveCredit(CustomerId.of("CUST-CK-006"), Money.aed(new BigDecimal("6000.00"))))
            .thenReturn(true);
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        loanService.originateCheckoutLoan(first, "idem-ck-pipe");
        assertThatThrownBy(() -> loanService.originateCheckoutLoan(distinctWithSamePipeJoin, "idem-ck-pipe"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Idempotency-Key");
    }
}
