package com.bank.loan.application;

import com.bank.loan.application.dto.CreateLoanRequest;
import com.bank.loan.application.dto.GeneratePreContractDisclosureRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.application.dto.PreContractDisclosureResponse;
import com.bank.loan.domain.*;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import com.bank.shared.kernel.event.DomainEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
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
    private final ConsumerCreditComplianceCalculator complianceCalculator;
    private final DomainEventPublisher domainEventPublisher;
    private final Clock clock;

    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService) {
        this(loanRepository, customerCreditService, new ConsumerCreditComplianceCalculator(), (DomainEventPublisher) null, Clock.systemUTC());
    }

    @Autowired
    public LoanManagementService(LoanRepository loanRepository,
                                CustomerCreditService customerCreditService,
                                ApplicationEventPublisher eventPublisher) {
        this(
            loanRepository,
            customerCreditService,
            new ConsumerCreditComplianceCalculator(),
            eventPublisher != null ? new DomainEventPublisher(eventPublisher) : null,
            Clock.systemUTC()
        );
    }

    LoanManagementService(LoanRepository loanRepository,
                          CustomerCreditService customerCreditService,
                          ConsumerCreditComplianceCalculator complianceCalculator,
                          ApplicationEventPublisher eventPublisher,
                          Clock clock) {
        this(
            loanRepository,
            customerCreditService,
            complianceCalculator,
            eventPublisher != null ? new DomainEventPublisher(eventPublisher) : null,
            clock
        );
    }

    LoanManagementService(LoanRepository loanRepository,
                          CustomerCreditService customerCreditService,
                          ConsumerCreditComplianceCalculator complianceCalculator,
                          DomainEventPublisher domainEventPublisher,
                          Clock clock) {
        this.loanRepository = Objects.requireNonNull(loanRepository, "LoanRepository cannot be null");
        this.customerCreditService = Objects.requireNonNull(customerCreditService, "CustomerCreditService cannot be null");
        this.complianceCalculator = complianceCalculator != null
            ? complianceCalculator
            : new ConsumerCreditComplianceCalculator();
        this.domainEventPublisher = domainEventPublisher;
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
     * LN-18: Generate statutory BSMV/KKDF tax, effective APR, and TKHK-6502 pre-contract disclosure.
     */
    @Transactional(readOnly = true)
    public PreContractDisclosureResponse generatePreContractDisclosure(
            GeneratePreContractDisclosureRequest request) {
        Objects.requireNonNull(request, "Pre-contract disclosure request cannot be null");
        Currency currency;
        try {
            currency = Currency.getInstance(request.currency());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported ISO-4217 currency code");
        }

        Instant generatedAt = clock.instant();
        LocalDate issuedOn = LocalDate.now(clock);
        PreContractDisclosure disclosure = complianceCalculator.generatePreContractDisclosure(
            CustomerId.of(request.customerId().trim()),
            request.purpose(),
            Money.of(request.principalAmount(), currency),
            InterestRate.of(request.nominalAnnualInterestRate()),
            LoanTerm.ofMonths(request.termInMonths()),
            Money.of(request.allocationFee(), currency),
            issuedOn,
            request.contractDate()
        );

        if (domainEventPublisher != null) {
            Money totalTax = disclosure.totalBsmvAmount().add(disclosure.totalKkdfAmount());
            PreContractDisclosureGeneratedEvent event = new PreContractDisclosureGeneratedEvent(
                disclosure.disclosureId(),
                disclosure.customerId(),
                disclosure.purpose(),
                disclosure.principalAmount(),
                disclosure.effectiveAnnualApr(),
                totalTax,
                generatedAt
            );
            domainEventPublisher.publish(event);
        }

        return PreContractDisclosureResponse.from(disclosure, generatedAt);
    }
}
