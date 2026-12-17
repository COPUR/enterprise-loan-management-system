package com.bank.loan.application;

import com.bank.loan.application.dto.CreateLoanRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.application.dto.RestructureLoanRequest;
import com.bank.loan.domain.*;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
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
    private final LoanRestructuringIdempotencyStore restructuringIdempotencyStore;

    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService) {
        this(loanRepository, customerCreditService, new BoundedAtomicLoanRestructuringIdempotencyStore());
    }

    @Autowired
    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService,
                                LoanRestructuringIdempotencyStore restructuringIdempotencyStore) {
        this.loanRepository = Objects.requireNonNull(loanRepository, "LoanRepository cannot be null");
        this.customerCreditService = Objects.requireNonNull(
            customerCreditService, "CustomerCreditService cannot be null");
        this.restructuringIdempotencyStore = restructuringIdempotencyStore != null
            ? restructuringIdempotencyStore
            : new BoundedAtomicLoanRestructuringIdempotencyStore();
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
        
        // Reserve credit for the customer
        customerCreditService.reserveCredit(loan.getCustomerId(), loan.getPrincipalAmount());
        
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
        Loan savedLoan = loanRepository.save(loan);
        
        return LoanResponse.from(savedLoan);
    }

    /**
     * LN-14: Restructure an active loan idempotently with human officer approval.
     */
    public LoanResponse restructureLoan(String loanId, RestructureLoanRequest request, String idempotencyKey) {
        if (request == null) {
            throw new IllegalArgumentException("Restructure request cannot be null");
        }
        if (request.newTermInMonths() == null || request.newAnnualInterestRate() == null) {
            throw new IllegalArgumentException("New term and interest rate are required");
        }
        String normalizedLoanId = requireNonBlank(loanId, "loanId");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key");

        LoanId id = LoanId.of(normalizedLoanId);
        Loan loan = loanRepository.findById(id)
            .orElseThrow(() -> LoanNotFoundException.withId(normalizedLoanId));

        String customerId = loan.getCustomerId().getValue();
        String scopedKey = customerId + ":" + normalizedLoanId + ":" + normalizedKey;
        String fingerprint = buildRestructuringFingerprint(customerId, normalizedLoanId, request);

        LoanRestructuringIdempotencyStore.Reservation reservation =
            restructuringIdempotencyStore.acquire(scopedKey, fingerprint);
        if (reservation.replay()) {
            return reservation.response();
        }

        registerRollbackCompensation(scopedKey, fingerprint);
        try {
            LocalDate effectiveDate = request.restructureDate() != null ? request.restructureDate() : LocalDate.now();
            loan.restructure(
                LoanTerm.ofMonths(request.newTermInMonths()),
                InterestRate.of(request.newAnnualInterestRate()),
                effectiveDate,
                request.reason(),
                request.approvedBy()
            );
            Loan savedLoan = loanRepository.save(loan);
            LoanResponse response = LoanResponse.from(savedLoan);
            restructuringIdempotencyStore.complete(scopedKey, fingerprint, response);
            return response;
        } catch (RuntimeException ex) {
            restructuringIdempotencyStore.release(scopedKey, fingerprint);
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
                    restructuringIdempotencyStore.releaseRolledBack(scopedKey, fingerprint);
                }
            }
        });
    }

    private static String buildRestructuringFingerprint(String customerId,
                                                       String loanId,
                                                       RestructureLoanRequest request) {
        String dateToken = request.restructureDate() != null ? request.restructureDate().toString() : "DEFAULT";
        String[] fields = {
            customerId,
            loanId,
            String.valueOf(request.newTermInMonths()),
            request.newAnnualInterestRate().stripTrailingZeros().toPlainString(),
            dateToken,
            request.reason() != null ? request.reason().trim() : "",
            request.approvedBy() != null ? request.approvedBy().trim() : ""
        };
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
