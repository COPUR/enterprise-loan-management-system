package com.bank.loan.infrastructure.repository;

import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanTerm;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OptimizedLoanRepositoryRestructuringTest {

    @Test
    void saveShouldPersistRestructuringAuditTrailAndRestructuredBasePrincipalWhenPresent() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query insertAuditQuery = mock(Query.class);
        Query updateLoanQuery = mock(Query.class);

        when(em.createNativeQuery(Mockito.contains("INSERT INTO loan_service.loan_restructurings")))
            .thenReturn(insertAuditQuery);
        when(em.createNativeQuery(Mockito.contains("UPDATE loan_service.loans")))
            .thenReturn(updateLoanQuery);
        for (Query q : List.of(insertAuditQuery, updateLoanQuery)) {
            when(q.setParameter(anyInt(), any())).thenReturn(q);
        }

        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-RS-PERSIST-1"),
            CustomerId.of("CUST-RS-PERSIST-1"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("9.50")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        loan.makePayment(Money.aed(new BigDecimal("2000.00")));
        LocalDate restructureDate = loan.getDisbursementDate().plusDays(10);
        loan.restructure(
            LoanTerm.ofMonths(24),
            InterestRate.of(new BigDecimal("6.50")),
            restructureDate,
            "Hardship extension",
            "OFFICER-42"
        );
        when(em.merge(loan)).thenReturn(loan);

        OptimizedLoanRepository repo = new OptimizedLoanRepository();
        Field emField = OptimizedLoanRepository.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(repo, em);

        Loan saved = repo.save(loan);

        assertThat(saved).isSameAs(loan);
        verify(em).merge(loan);
        verify(insertAuditQuery).executeUpdate();
        verify(updateLoanQuery).executeUpdate();
    }
}
