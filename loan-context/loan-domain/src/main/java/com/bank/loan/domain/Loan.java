package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.AggregateRoot;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Loan Aggregate Root
 * 
 * Represents a financial loan with its terms, payment schedule,
 * and business rules for loan lifecycle management.
 */
public class Loan extends AggregateRoot<LoanId> {
    
    private static final Money MIN_LOAN_AMOUNT = Money.aed(new BigDecimal("1000.00"));
    private static final Money MAX_LOAN_AMOUNT = Money.aed(new BigDecimal("500000.00"));
    private static final int MIN_INSTALLMENTS = 6;
    private static final int MAX_INSTALLMENTS = 60;
    
    private LoanId loanId;
    private CustomerId customerId;
    private Money principalAmount;
    private InterestRate interestRate;
    private LoanTerm loanTerm;
    private LoanStatus status;
    private LocalDate applicationDate;
    private LocalDate approvalDate;
    private LocalDate disbursementDate;
    private LocalDate maturityDate;
    private Money outstandingBalance;
    private List<LoanInstallment> installments;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    
    // Private constructor for JPA
    protected Loan() {
        this.installments = new ArrayList<>();
    }
    
    private Loan(LoanId loanId, CustomerId customerId, Money principalAmount,
                InterestRate interestRate, LoanTerm loanTerm) {
        this();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.principalAmount = Objects.requireNonNull(principalAmount, "Principal amount cannot be null");
        this.interestRate = Objects.requireNonNull(interestRate, "Interest rate cannot be null");
        this.loanTerm = Objects.requireNonNull(loanTerm, "Loan term cannot be null");
        this.status = LoanStatus.CREATED;
        this.applicationDate = LocalDate.now();
        this.outstandingBalance = principalAmount;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
        
        validateLoanData();
        
        // Domain event
        addDomainEvent(new LoanCreatedEvent(loanId, customerId, principalAmount));
    }
    
    private Loan(LoanId loanId, CustomerId customerId, Money principalAmount,
                InterestRate interestRate, LoanTerm loanTerm, boolean generateInstallments) {
        this(loanId, customerId, principalAmount, interestRate, loanTerm);
        
        if (generateInstallments) {
            validateInstallmentGenerationRules();
            generateInstallments();
        }
    }
    
    public static Loan create(LoanId loanId, CustomerId customerId, Money principalAmount,
                             InterestRate interestRate, LoanTerm loanTerm) {
        return new Loan(loanId, customerId, principalAmount, interestRate, loanTerm);
    }
    
    public static Loan createWithInstallments(LoanId loanId, CustomerId customerId, Money principalAmount,
                                            InterestRate interestRate, LoanTerm loanTerm) {
        return new Loan(loanId, customerId, principalAmount, interestRate, loanTerm, true);
    }
    
    private void validateLoanData() {
        if (principalAmount.isNegative() || principalAmount.isZero()) {
            throw new IllegalArgumentException("Principal amount must be positive");
        }
        if (interestRate.isNegative()) {
            throw new IllegalArgumentException("Interest rate cannot be negative");
        }
        if (loanTerm.getMonths() <= 0) {
            throw new IllegalArgumentException("Loan term must be positive");
        }
    }
    
    private void validateInstallmentGenerationRules() {
        if (principalAmount.compareTo(MIN_LOAN_AMOUNT) < 0) {
            throw new IllegalArgumentException(
                String.format("Loan amount must be at least %s", MIN_LOAN_AMOUNT));
        }
        if (principalAmount.compareTo(MAX_LOAN_AMOUNT) > 0) {
            throw new IllegalArgumentException(
                String.format("Loan amount cannot exceed %s", MAX_LOAN_AMOUNT));
        }
        if (loanTerm.getMonths() < MIN_INSTALLMENTS) {
            throw new IllegalArgumentException(
                String.format("Loan term must be at least %d months", MIN_INSTALLMENTS));
        }
        if (loanTerm.getMonths() > MAX_INSTALLMENTS) {
            throw new IllegalArgumentException(
                String.format("Loan term cannot exceed %d months", MAX_INSTALLMENTS));
        }
    }
    
    @Override
    public LoanId getId() {
        return loanId;
    }
    
    public CustomerId getCustomerId() {
        return customerId;
    }
    
    public Money getPrincipalAmount() {
        return principalAmount;
    }
    
    public InterestRate getInterestRate() {
        return interestRate;
    }
    
    public LoanTerm getLoanTerm() {
        return loanTerm;
    }
    
    public LoanStatus getStatus() {
        return status;
    }
    
    public LocalDate getApplicationDate() {
        return applicationDate;
    }
    
    public LocalDate getApprovalDate() {
        return approvalDate;
    }
    
    public LocalDate getDisbursementDate() {
        return disbursementDate;
    }
    
    public LocalDate getMaturityDate() {
        return maturityDate;
    }
    
    public Money getOutstandingBalance() {
        return outstandingBalance;
    }
    
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
    
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
    
    public void approve() {
        if (!status.canBeApproved()) {
            throw new IllegalStateException("Loan cannot be approved in current status: " + status);
        }
        this.status = LoanStatus.APPROVED;
        this.approvalDate = LocalDate.now();
        this.updatedAt = LocalDateTime.now();
        
        addDomainEvent(new LoanApprovedEvent(loanId, customerId, principalAmount));
    }
    
    public void reject(String reason) {
        if (!status.canBeRejected()) {
            throw new IllegalStateException("Loan cannot be rejected in current status: " + status);
        }
        this.status = LoanStatus.REJECTED;
        this.updatedAt = LocalDateTime.now();
        
        addDomainEvent(new LoanRejectedEvent(loanId, customerId, reason));
    }
    
    public void disburse() {
        if (!status.canBeDisbursed()) {
            throw new IllegalStateException("Loan cannot be disbursed in current status: " + status);
        }
        this.status = LoanStatus.DISBURSED;
        this.disbursementDate = LocalDate.now();
        this.maturityDate = calculateMaturityDate();
        this.updatedAt = LocalDateTime.now();
        
        addDomainEvent(new LoanDisbursedEvent(loanId, customerId, principalAmount, disbursementDate));
    }
    
    public void cancel(String reason) {
        if (!status.canBeCancelled()) {
            throw new IllegalStateException("Loan cannot be cancelled in current status: " + status);
        }
        this.status = LoanStatus.CANCELLED;
        this.updatedAt = LocalDateTime.now();
        
        addDomainEvent(new LoanCancelledEvent(loanId, customerId, reason));
    }
    
    /**
     * Process a payment against the loan
     * 
     * Refactored following GRASP principles:
     * - Single Responsibility: Each method has one clear purpose
     * - Low Coupling: Minimal dependencies between methods
     * - High Cohesion: All methods work together for payment processing
     * 
     * @param paymentAmount The amount to be paid
     * @return PaymentResult containing payment processing details
     */
    public PaymentResult makePayment(Money paymentAmount) {
        validatePaymentPreconditions(paymentAmount);
        
        PaymentDistribution distribution = distributePaymentAcrossInstallments(paymentAmount);
        applyPaymentToInstallments(paymentAmount);
        updateLoanBalance(distribution);
        updateLoanStatus();
        publishPaymentEvents(distribution);
        
        return createPaymentResult(distribution);
    }

    private void applyPaymentToInstallments(Money paymentAmount) {
        Money remainingToApply = paymentAmount;
        for (LoanInstallment installment : installments) {
            if (remainingToApply.isZero()) {
                break;
            }
            if (installment.isPaid()) {
                continue;
            }
            Money dueRemaining = installment.getRemainingAmount();
            Money slice = remainingToApply.compareTo(dueRemaining) >= 0 ? dueRemaining : remainingToApply;
            if (slice.isPositive()) {
                installment.makePayment(slice);
                remainingToApply = remainingToApply.subtract(slice);
            }
        }
    }

    /**
     * Validate all preconditions for payment processing
     * 
     * Single Responsibility: Only validates payment preconditions
     */
    private void validatePaymentPreconditions(Money paymentAmount) {
        validateLoanStatusForPayment();
        validatePaymentAmount(paymentAmount);
        validatePaymentAgainstBalance(paymentAmount);
    }

    /**
     * Validate loan status allows payments
     */
    private void validateLoanStatusForPayment() {
        if (!status.canAcceptPayments()) {
            throw new IllegalStateException(
                String.format("Loan cannot accept payments in current status: %s", status)
            );
        }
    }

    /**
     * Validate payment amount is positive
     */
    private void validatePaymentAmount(Money paymentAmount) {
        if (paymentAmount == null) {
            throw new IllegalArgumentException("Payment amount cannot be null");
        }
        if (paymentAmount.isNegative() || paymentAmount.isZero()) {
            throw new IllegalArgumentException("Payment amount must be positive");
        }
    }

    /**
     * Validate payment doesn't exceed outstanding balance
     */
    private void validatePaymentAgainstBalance(Money paymentAmount) {
        if (paymentAmount.compareTo(outstandingBalance) > 0) {
            throw new IllegalArgumentException(
                String.format("Payment amount (%s) cannot exceed outstanding balance (%s)", 
                    paymentAmount, outstandingBalance)
            );
        }
    }

    /**
     * Distribute payment across loan installments
     * 
     * High Cohesion: Focused on payment distribution logic
     */
    private PaymentDistribution distributePaymentAcrossInstallments(Money paymentAmount) {
        Money previousBalance = this.outstandingBalance;
        Money principalPayment = calculatePrincipalPayment(paymentAmount);
        Money interestPayment = calculateInterestPayment(paymentAmount);
        
        PaymentDistribution distribution = PaymentDistribution.builder()
            .totalPayment(paymentAmount)
            .principalPayment(principalPayment)
            .interestPayment(interestPayment)
            .feePayment(Money.zero(paymentAmount.getCurrency()))
            .previousBalance(previousBalance)
            .paymentDate(LocalDate.now())
            .build();
            
        distribution.validate();
        return distribution;
    }

    /**
     * Calculate principal portion of payment
     */
    private Money calculatePrincipalPayment(Money paymentAmount) {
        // Simplified: For now, entire payment goes to principal
        // In a more sophisticated system, this would account for
        // accrued interest, payment allocation rules, etc.
        return paymentAmount;
    }

    /**
     * Calculate interest portion of payment
     */
    private Money calculateInterestPayment(Money paymentAmount) {
        // Simplified: No interest calculation for now
        // In production, this would calculate accrued interest
        return Money.zero(paymentAmount.getCurrency());
    }

    /**
     * Update loan balance with payment distribution
     * 
     * Single Responsibility: Only updates financial balances
     */
    private void updateLoanBalance(PaymentDistribution distribution) {
        this.outstandingBalance = this.outstandingBalance.subtract(distribution.getPrincipalPayment());
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Update loan status based on current balance
     * 
     * Information Expert: Loan knows its own status rules
     */
    private void updateLoanStatus() {
        if (this.outstandingBalance.isZero()) {
            this.status = LoanStatus.FULLY_PAID;
        }
        // Could add other status transitions here (e.g., CURRENT, OVERDUE)
    }

    /**
     * Publish relevant domain events for payment processing
     * 
     * Low Coupling: Encapsulates event publishing logic
     */
    private void publishPaymentEvents(PaymentDistribution distribution) {
        // Publish payment made event
        addDomainEvent(new LoanPaymentMadeEvent(
            loanId, 
            customerId, 
            distribution.getTotalPayment(),
            distribution.getPreviousBalance(),
            outstandingBalance
        ));
        
        // Publish fully paid event if applicable
        if (this.outstandingBalance.isZero()) {
            addDomainEvent(new LoanFullyPaidEvent(loanId, customerId));
        }
    }

    /**
     * Create comprehensive payment result
     * 
     * Creator Pattern: Loan creates its own payment results
     */
    private PaymentResult createPaymentResult(PaymentDistribution distribution) {
        PaymentResult result = PaymentResult.builder()
            .loanId(loanId)
            .paymentId(PaymentId.generate())
            .paymentDistribution(distribution)
            .newOutstandingBalance(outstandingBalance)
            .loanStatus(status)
            .paymentProcessedAt(LocalDateTime.now())
            .success(true)
            .build();
            
        result.validate();
        return result;
    }
    
    private LocalDate calculateMaturityDate() {
        return disbursementDate.plusMonths(loanTerm.getMonths());
    }
    
    public boolean isOverdue() {
        return LocalDate.now().isAfter(maturityDate) && !outstandingBalance.isZero();
    }
    
    public Money calculateMonthlyPayment() {
        if (loanTerm.getMonths() == 0) {
            return principalAmount;
        }
        
        // Business rule: For very short-term loans (1 month), return principal only
        if (loanTerm.getMonths() == 1) {
            return principalAmount;
        }
        
        BigDecimal monthlyRate = interestRate.getMonthlyRate();
        if (monthlyRate.compareTo(BigDecimal.ZERO) == 0) {
            return principalAmount.divide(BigDecimal.valueOf(loanTerm.getMonths()));
        }
        
        // PMT formula: P * [r(1+r)^n] / [(1+r)^n - 1]
        BigDecimal onePlusRate = BigDecimal.ONE.add(monthlyRate);
        BigDecimal onePlusRateToN = onePlusRate.pow(loanTerm.getMonths());
        BigDecimal numerator = monthlyRate.multiply(onePlusRateToN);
        BigDecimal denominator = onePlusRateToN.subtract(BigDecimal.ONE);
        BigDecimal paymentFactor = numerator.divide(denominator, 10, java.math.RoundingMode.HALF_UP);
        
        return principalAmount.multiply(paymentFactor);
    }
    
    // Archive business logic methods
    public List<LoanInstallment> getInstallments() {
        return new ArrayList<>(installments);
    }
    
    public Money getTotalInstallmentAmount() {
        return installments.stream()
            .map(LoanInstallment::getAmount)
            .reduce(Money.zero(principalAmount.getCurrency()), Money::add);
    }
    
    public Money getTotalInterest() {
        return getTotalInstallmentAmount().subtract(principalAmount);
    }
    
    public Money getRemainingInstallmentAmount() {
        return installments.stream()
            .filter(installment -> !installment.isPaid())
            .map(LoanInstallment::getAmount)
            .reduce(Money.zero(principalAmount.getCurrency()), Money::add);
    }
    
    public int getRemainingInstallments() {
        return (int) installments.stream()
            .filter(installment -> !installment.isPaid())
            .count();
    }
    
    public boolean isFullyPaid() {
        return installments.stream().allMatch(LoanInstallment::isPaid);
    }
    
    public List<LoanInstallment> getOverdueInstallments() {
        LocalDate today = LocalDate.now();
        return installments.stream()
            .filter(installment -> !installment.isPaid() && installment.getDueDate().isBefore(today))
            .toList();
    }

    /**
     * LN-13: Assesses overdue installments and days past due as of {@code assessmentDate}.
     */
    public DunningAssessment assessDunning(LocalDate assessmentDate) {
        if (assessmentDate == null) {
            throw new IllegalArgumentException("Assessment date cannot be null");
        }
        if (!status.canAcceptPayments() || !outstandingBalance.isPositive()) {
            return new DunningAssessment(
                loanId,
                assessmentDate,
                0,
                0L,
                Money.zero(principalAmount.getCurrency()),
                status,
                null
            );
        }
        int overdueCount = 0;
        long maxDaysPastDue = 0L;
        Money overdueTotal = Money.zero(principalAmount.getCurrency());

        if (!installments.isEmpty()) {
            for (LoanInstallment installment : installments) {
                if (!installment.isPaid() && installment.getDueDate().isBefore(assessmentDate)) {
                    overdueCount++;
                    overdueTotal = overdueTotal.add(installment.getRemainingAmount());
                    long dpd = ChronoUnit.DAYS.between(installment.getDueDate(), assessmentDate);
                    if (dpd > maxDaysPastDue) {
                        maxDaysPastDue = dpd;
                    }
                }
            }
            if (overdueTotal.compareTo(outstandingBalance) > 0) {
                overdueTotal = outstandingBalance;
            }
        } else {
            if (maturityDate != null && maturityDate.isBefore(assessmentDate)) {
                overdueCount = 1;
                overdueTotal = outstandingBalance;
                maxDaysPastDue = ChronoUnit.DAYS.between(maturityDate, assessmentDate);
            } else if (loanTerm != null && loanTerm.getMonths() > 0) {
                LocalDate scheduleStart = applicationDate != null ? applicationDate : disbursementDate;
                Money monthlyPayment = calculateMonthlyPayment();
                Money remainingPaidPrincipal = principalAmount.subtract(outstandingBalance);
                Money principalPerInstallment = principalAmount.divide(BigDecimal.valueOf(loanTerm.getMonths()));
                for (int i = 1; i <= loanTerm.getMonths() && scheduleStart != null; i++) {
                    LocalDate dueDate = scheduleStart.plusMonths(i);
                    if (!dueDate.isBefore(assessmentDate)) {
                        break;
                    }
                    if (remainingPaidPrincipal.compareTo(principalPerInstallment) >= 0) {
                        remainingPaidPrincipal = remainingPaidPrincipal.subtract(principalPerInstallment);
                        continue;
                    }
                    overdueCount++;
                    overdueTotal = overdueTotal.add(monthlyPayment);
                    long dpd = ChronoUnit.DAYS.between(dueDate, assessmentDate);
                    if (dpd > maxDaysPastDue) {
                        maxDaysPastDue = dpd;
                    }
                }
                if (overdueTotal.compareTo(outstandingBalance) > 0) {
                    overdueTotal = outstandingBalance;
                }
            }
        }

        return new DunningAssessment(
            loanId,
            assessmentDate,
            overdueCount,
            maxDaysPastDue,
            overdueTotal,
            status,
            null
        );
    }

    /**
     * LN-13: Records a collections/dunning action for an overdue payable loan and escalates to DEFAULTED after 30+ DPD.
     */
    public DunningAssessment recordDunningAction(LocalDate assessmentDate, DunningAction action, String notes) {
        return recordDunningAction(assessmentDate, action, notes, LocalDate.now());
    }

    /**
     * LN-13: Records a collections/dunning action against an explicit current business date so future dates are rejected.
     */
    public DunningAssessment recordDunningAction(
            LocalDate assessmentDate,
            DunningAction action,
            String notes,
            LocalDate businessDate) {
        if (assessmentDate == null) {
            throw new IllegalArgumentException("Assessment date cannot be null");
        }
        LocalDate effectiveBusinessDate = businessDate != null ? businessDate : LocalDate.now();
        if (assessmentDate.isAfter(effectiveBusinessDate)) {
            throw new IllegalArgumentException(
                "Assessment date cannot be in the future when recording a dunning action: " + assessmentDate
            );
        }
        if (action == null) {
            throw new IllegalArgumentException("Dunning action cannot be null");
        }
        if (notes == null || notes.isBlank()) {
            throw new IllegalArgumentException("Dunning notes cannot be blank");
        }
        if (!status.canAcceptPayments()) {
            throw new IllegalStateException(
                String.format("Loan in status %s cannot execute dunning action", status)
            );
        }

        DunningAssessment current = assessDunning(assessmentDate);
        if (current.overdueInstallmentCount() == 0 || current.daysPastDue() <= 0) {
            throw new IllegalStateException("Loan has no overdue installments as of " + assessmentDate);
        }
        if (action == DunningAction.FINAL_NOTICE && current.daysPastDue() < 15) {
            throw new IllegalStateException("FINAL_NOTICE requires at least 15 days past due");
        }
        if (action == DunningAction.DEFAULT_ESCALATION && current.daysPastDue() < 30) {
            throw new IllegalStateException("DEFAULT_ESCALATION requires at least 30 days past due");
        }

        if (action == DunningAction.DEFAULT_ESCALATION) {
            this.status = LoanStatus.DEFAULTED;
        }
        this.updatedAt = LocalDateTime.now();

        String cleanNotes = notes.trim();
        addDomainEvent(new LoanDunningRecordedEvent(
            loanId,
            customerId,
            assessmentDate,
            action,
            current.daysPastDue(),
            current.overdueAmount(),
            this.status,
            cleanNotes
        ));

        return new DunningAssessment(
            loanId,
            assessmentDate,
            current.overdueInstallmentCount(),
            current.daysPastDue(),
            current.overdueAmount(),
            this.status,
            action
        );
    }
    
    private void generateInstallments() {
        Money monthlyPayment = calculateMonthlyPayment();
        LocalDate currentDueDate = applicationDate.plusMonths(1);
        
        for (int i = 1; i <= loanTerm.getMonths(); i++) {
            LoanInstallment installment = LoanInstallment.create(
                loanId, customerId, i, monthlyPayment, currentDueDate);
            installments.add(installment);
            currentDueDate = currentDueDate.plusMonths(1);
        }
    }
}
