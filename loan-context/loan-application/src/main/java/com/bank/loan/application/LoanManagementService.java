package com.bank.loan.application;

import com.bank.loan.application.dto.CheckoutLoanRequest;
import com.bank.loan.application.dto.CreateLoanRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.domain.*;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Locale;
import java.util.Objects;

/**
 * Application Service for Loan Management
 * 
 * Implements functional requirements:
 * - FR-005: Loan Application & Origination
 * - FR-006: Loan Approval Workflow
 * - FR-007: Loan Disbursement
 * - FR-008: Loan Payment Processing
 */
@Service("loanService")
@Transactional
public class LoanManagementService {
    
    private final LoanRepository loanRepository;
    private final CustomerCreditService customerCreditService;
    private final CheckoutIdempotencyStore checkoutIdempotencyStore;
    @Value("${lend.checkout.enabled:true}")
    private boolean checkoutEnabled = true;

    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService) {
        this(loanRepository, customerCreditService, new BoundedAtomicCheckoutIdempotencyStore());
    }

    @Autowired
    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService,
                                CheckoutIdempotencyStore checkoutIdempotencyStore) {
        this.loanRepository = loanRepository;
        this.customerCreditService = customerCreditService;
        this.checkoutIdempotencyStore = checkoutIdempotencyStore != null
            ? checkoutIdempotencyStore
            : new BoundedAtomicCheckoutIdempotencyStore();
    }

    public void setCheckoutEnabled(boolean checkoutEnabled) {
        this.checkoutEnabled = checkoutEnabled;
    }
    
    /**
     * FR-005: Create a new loan application
     */
    public LoanResponse createLoanApplication(CreateLoanRequest request) {
        // Validate request
        request.validate();
        
        CustomerId customerId = CustomerId.of(request.customerId());
        Money principalAmount = request.getPrincipalAsMoney();
        
        // Check customer credit availability
        if (!customerCreditService.hasAvailableCredit(customerId, principalAmount)) {
            Money availableCredit = customerCreditService.getAvailableCredit(customerId);
            throw InsufficientCreditException.forCustomer(
                request.customerId(), 
                principalAmount.toString(), 
                availableCredit.toString());
        }
        
        // Create loan
        Loan loan = Loan.create(
            LoanId.generate(),
            customerId,
            principalAmount,
            InterestRate.of(request.annualInterestRate()),
            LoanTerm.ofMonths(request.termInMonths())
        );
        
        // Save loan
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }
    
    /**
     * FR-006: Approve a loan application
     */
    public LoanResponse approveLoan(String loanId) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        loan.approve();
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }
    
    /**
     * FR-006: Reject a loan application
     */
    public LoanResponse rejectLoan(String loanId, String reason) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        loan.reject(reason);
        if (loan.isCreditReserved()) {
            customerCreditService.releaseCredit(loan.getCustomerId(), loan.getPrincipalAmount());
            loan.clearCreditReservation();
        }
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }
    
    /**
     * FR-007: Disburse an approved loan
     */
    public LoanResponse disburseLoan(String loanId) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        // Reserve credit once per loan lifecycle (checkout origination may already hold reservation)
        if (!loan.isCreditReserved()) {
            customerCreditService.reserveCredit(loan.getCustomerId(), loan.getPrincipalAmount());
            loan.markCreditReserved();
        }
        
        loan.disburse();
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }
    
    /**
     * FR-008: Process a loan payment
     */
    public LoanResponse makePayment(String loanId, Money paymentAmount) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        boolean wasFullyPaid = loan.getOutstandingBalance().equals(paymentAmount);
        
        loan.makePayment(paymentAmount);
        
        // If loan is fully paid, release the reserved credit
        if (wasFullyPaid) {
            customerCreditService.releaseCredit(loan.getCustomerId(), loan.getPrincipalAmount());
        }
        
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }
    
    /**
     * FR-005: Find loan by ID
     */
    @Transactional(readOnly = true)
    public LoanResponse findLoanById(String loanId) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        return LoanResponse.from(loan);
    }

    /**
     * Resolve customer ID for authorization checks
     */
    @Transactional(readOnly = true)
    public String getCustomerIdForLoan(String loanId) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));

        return loan.getCustomerId().getValue();
    }
    
    /**
     * FR-008: Cancel a loan application
     */
    public LoanResponse cancelLoan(String loanId, String reason) {
        LoanId id = LoanId.of(loanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(loanId));
        
        loan.cancel(reason);
        if (loan.isCreditReserved()) {
            customerCreditService.releaseCredit(loan.getCustomerId(), loan.getPrincipalAmount());
            loan.clearCreditReservation();
        }
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }

    /**
     * LN-07: Idempotently originate a shopping loan at checkout (up to 36 months) and reserve credit.
     */
    public LoanResponse originateCheckoutLoan(CheckoutLoanRequest request, String idempotencyKey) {
        if (!checkoutEnabled) {
            throw new CheckoutFeatureDisabledException("Shopping checkout loan origination is disabled");
        }
        if (request == null) {
            throw new IllegalArgumentException("Checkout loan request cannot be null");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key is required for checkout loan origination");
        }
        if (request.customerId() == null || request.customerId().isBlank()) {
            throw new IllegalArgumentException("Customer ID cannot be null or blank");
        }
        if (request.principalAmount() == null || request.principalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Principal amount must be positive");
        }
        if (request.currency() == null || request.currency().isBlank()) {
            throw new IllegalArgumentException("Currency cannot be null or blank");
        }
        if (request.annualInterestRate() == null || request.termInMonths() == null) {
            throw new IllegalArgumentException("Interest rate and term are required");
        }

        String normalizedKey = request.customerId().trim() + ":" + idempotencyKey.trim();
        Currency currency = Currency.getInstance(request.currency().trim().toUpperCase(Locale.ROOT));
        Money principalAmount = Money.of(request.principalAmount(), currency);
        String fingerprint = String.join("|",
            principalAmount.getAmount().stripTrailingZeros().toPlainString(),
            currency.getCurrencyCode(),
            request.annualInterestRate().stripTrailingZeros().toPlainString(),
            request.termInMonths().toString(),
            Objects.toString(request.merchantId(), "").trim(),
            Objects.toString(request.orderId(), "").trim(),
            Objects.toString(request.lenderId(), "").trim()
        );

        CheckoutIdempotencyStore.Reservation reservation =
            checkoutIdempotencyStore.acquire(normalizedKey, fingerprint);
        if (reservation.replay()) {
            return reservation.response();
        }

        boolean reservedInThisCall = false;
        CustomerId customerId = CustomerId.of(request.customerId().trim());
        try {
            if (!customerCreditService.hasAvailableCredit(customerId, principalAmount)) {
                Money availableCredit = customerCreditService.getAvailableCredit(customerId);
                throw InsufficientCreditException.forCustomer(
                    customerId.getValue(),
                    principalAmount.toString(),
                    availableCredit.toString()
                );
            }

            Loan loan = Loan.createShoppingCheckoutLoan(
                LoanId.generate(),
                customerId,
                principalAmount,
                InterestRate.of(request.annualInterestRate()),
                LoanTerm.ofMonths(request.termInMonths()),
                request.merchantId(),
                request.orderId(),
                request.lenderId()
            );
            if (!customerCreditService.reserveCredit(customerId, principalAmount)) {
                throw InsufficientCreditException.forCustomer(
                    customerId.getValue(),
                    principalAmount.toString(),
                    customerCreditService.getAvailableCredit(customerId).toString()
                );
            }
            reservedInThisCall = true;
            loan.markCreditReserved();

            Loan savedLoan = loanRepository.save(loan);
            LoanResponse response = LoanResponse.from(savedLoan);
            checkoutIdempotencyStore.complete(normalizedKey, fingerprint, response);
            return response;
        } catch (RuntimeException ex) {
            if (reservedInThisCall) {
                try {
                    customerCreditService.releaseCredit(customerId, principalAmount);
                } catch (RuntimeException releaseEx) {
                    ex.addSuppressed(releaseEx);
                }
            }
            checkoutIdempotencyStore.release(normalizedKey, fingerprint);
            throw ex;
        }
    }
}
