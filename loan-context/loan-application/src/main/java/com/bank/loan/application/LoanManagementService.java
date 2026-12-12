package com.bank.loan.application;

import com.bank.loan.application.dto.CreateLoanRequest;
import com.bank.loan.application.dto.GeneratePreApprovedOfferRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.application.dto.PreApprovedOfferResponse;
import com.bank.loan.domain.*;
import com.bank.loan.domain.service.LoanEligibilityService;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
    
    private static final int MAX_EXISTING_ACTIVE_LOANS = 3;

    private final LoanRepository loanRepository;
    private final CustomerCreditService customerCreditService;
    private final LoanEligibilityService loanEligibilityService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService) {
        this(loanRepository, customerCreditService, new LoanEligibilityService(), null, Clock.systemUTC());
    }

    @Autowired
    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService,
                                ApplicationEventPublisher eventPublisher) {
        this(loanRepository, customerCreditService, new LoanEligibilityService(), eventPublisher, Clock.systemUTC());
    }

    LoanManagementService(LoanRepository loanRepository,
                          CustomerCreditService customerCreditService,
                          LoanEligibilityService loanEligibilityService,
                          ApplicationEventPublisher eventPublisher,
                          Clock clock) {
        this.loanRepository = Objects.requireNonNull(loanRepository, "LoanRepository cannot be null");
        this.customerCreditService = Objects.requireNonNull(customerCreditService, "CustomerCreditService cannot be null");
        this.loanEligibilityService = loanEligibilityService != null
            ? loanEligibilityService
            : new LoanEligibilityService();
        this.eventPublisher = eventPublisher;
        this.clock = clock != null ? clock : Clock.systemUTC();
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
     * LN-11: Evaluate and generate a 15-day pre-approved limit and offer using soft assessment only
     * (no hard credit bureau impact until customer acceptance).
     */
    public PreApprovedOfferResponse generatePreApprovedOffer(GeneratePreApprovedOfferRequest request) {
        Objects.requireNonNull(request, "Pre-approved offer request cannot be null");
        CustomerId customerId = CustomerId.of(request.customerId().trim());
        List<Loan> existingLoans = loanRepository.findByCustomerId(customerId);
        int activeCount = existingLoans == null ? 0 : (int) existingLoans.stream()
            .filter(loan -> loan.getStatus().isActivePaymentStatus())
            .count();
        if (activeCount >= MAX_EXISTING_ACTIVE_LOANS) {
            throw new PreQualificationRejectedException(
                "Customer is not pre-qualified due to maximum active loan obligations"
            );
        }

        boolean customerActive = customerCreditService.isCustomerActive(customerId);
        if (!customerActive) {
            throw new PreQualificationRejectedException(
                "Customer is not pre-qualified for a pre-approved loan offer"
            );
        }

        Instant assessedAt = clock.instant();
        LocalDate effectiveDate = LocalDate.now(clock);
        PreQualificationProfile profile = new PreQualificationProfile(
            customerId,
            customerActive,
            request.creditScore(),
            request.dateOfBirth(),
            request.monthlyIncome(),
            request.existingMonthlyObligations(),
            activeCount
        );
        PreApprovedOffer offer = loanEligibilityService.generatePreApprovedOffer(profile, effectiveDate);
        if (eventPublisher != null) {
            for (DomainEvent event : offer.getDomainEvents()) {
                eventPublisher.publishEvent((Object) event);
            }
        }
        offer.clearDomainEvents();
        return PreApprovedOfferResponse.from(offer, effectiveDate, assessedAt);
    }
}
