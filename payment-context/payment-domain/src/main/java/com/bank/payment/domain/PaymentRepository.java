package com.bank.payment.domain;

import com.bank.shared.kernel.domain.CustomerId;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Repository interface for Payment aggregate
 * 
 * This is a domain service interface that will be implemented
 * by the infrastructure layer following DDD patterns
 */
public interface PaymentRepository {
    
    /**
     * Save a payment aggregate
     */
    Payment save(Payment payment);
    
    /**
     * Find payment by ID
     */
    Optional<Payment> findById(PaymentId paymentId);

    /**
     * Find all payments
     */
    List<Payment> findAll();
    
    /**
     * Find all payments for a customer
     */
    List<Payment> findByCustomerId(CustomerId customerId);
    
    /**
     * Find payments by status
     */
    List<Payment> findByStatus(PaymentStatus status);
    
    /**
     * Find payments by date range
     */
    List<Payment> findByDateRange(LocalDate startDate, LocalDate endDate);
    
    /**
     * Find payments by account
     */
    List<Payment> findByFromAccountId(AccountId accountId);
    
    /**
     * Find payments by account
     */
    List<Payment> findByToAccountId(AccountId accountId);
    
    /**
     * Check if payment exists
     */
    boolean existsById(PaymentId paymentId);
    
    /**
     * Delete a payment
     */
    void delete(Payment payment);
    
    /**
     * Find failed payments for retry
     */
    List<Payment> findFailedPayments();
    
    /**
     * Find pending payments older than specified hours
     */
    List<Payment> findPendingPaymentsOlderThan(int hours);

    /**
     * Execute a bounded, ordered search in the persistence adapter.
     */
    PaymentSearchResult search(PaymentSearchCriteria criteria, PaymentPageRequest pageRequest);

    record PaymentSearchCriteria(
        String customerId,
        PaymentStatus status,
        String fromAccountId,
        String toAccountId,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        LocalDateTime startDate,
        LocalDateTime endDate
    ) {
        public PaymentSearchCriteria {
            if (minAmount != null && minAmount.signum() < 0) {
                throw new IllegalArgumentException("Minimum amount must be >= 0");
            }
            if (maxAmount != null && maxAmount.signum() < 0) {
                throw new IllegalArgumentException("Maximum amount must be >= 0");
            }
            if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
                throw new IllegalArgumentException("Minimum amount must not exceed maximum amount");
            }
            if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
                throw new IllegalArgumentException("Start date must not be after end date");
            }
        }
    }

    record PaymentPageRequest(int page, int size) {
        public PaymentPageRequest {
            if (page < 0) {
                throw new IllegalArgumentException("Page must be >= 0");
            }
            if (size < 1 || size > 100) {
                throw new IllegalArgumentException("Page size must be between 1 and 100");
            }
        }

        public long offset() {
            return (long) page * size;
        }
    }

    record PaymentSearchResult(List<Payment> content, long total, int page, int size) {
        public PaymentSearchResult {
            content = List.copyOf(content);
        }
    }
}
