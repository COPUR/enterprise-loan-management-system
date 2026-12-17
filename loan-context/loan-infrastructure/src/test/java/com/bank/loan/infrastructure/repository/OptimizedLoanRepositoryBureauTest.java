package com.bank.loan.infrastructure.repository;

import com.bank.loan.domain.BureauProvider;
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
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OptimizedLoanRepositoryBureauTest {

    @Test
    void saveShouldPersistLatestBureauAssessmentAuditAndLoanColumnsWhenPresent() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query insertAuditQuery = mock(Query.class);
        Query updateLoanQuery = mock(Query.class);

        when(em.createNativeQuery(Mockito.contains("INSERT INTO loan_service.loan_bureau_assessments")))
            .thenReturn(insertAuditQuery);
        when(em.createNativeQuery(Mockito.contains("UPDATE loan_service.loans")))
            .thenReturn(updateLoanQuery);
        for (Query q : List.of(insertAuditQuery, updateLoanQuery)) {
            when(q.setParameter(anyInt(), any())).thenReturn(q);
        }

        Loan loan = Loan.create(
            LoanId.of("LOAN-PERSIST-01"),
            CustomerId.of("CUST-PERSIST-01"),
            Money.aed(new BigDecimal("20000.00")),
            InterestRate.of(new BigDecimal("6.5")),
            LoanTerm.ofMonths(12)
        );
        loan.recordBureauCreditScore(
            BureauProvider.KKB,
            "CONSENT-PERSIST-01",
            true,
            1510,
            Instant.parse("2026-12-17T08:15:00Z")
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
