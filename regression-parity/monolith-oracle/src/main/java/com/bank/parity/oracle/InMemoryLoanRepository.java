package com.bank.parity.oracle;

import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stand-in for OptimizedLoanRepository, which cannot persist: {@code Loan} has no JPA mapping, so every
 * monolith write would fail with "Unknown entity". Keeps the aggregate as the monolith's service left it.
 */
@Repository
public class InMemoryLoanRepository implements LoanRepository {

    private final Map<String, Loan> loans = new ConcurrentHashMap<>();

    @Override
    public Loan save(Loan loan) {
        loans.put(loan.getId().getValue(), loan);
        return loan;
    }

    @Override
    public Optional<Loan> findById(LoanId loanId) {
        return Optional.ofNullable(loans.get(loanId.getValue()));
    }

    @Override
    public List<Loan> findByCustomerId(CustomerId customerId) {
        return loans.values().stream().filter(l -> l.getCustomerId().equals(customerId)).toList();
    }

    @Override
    public List<Loan> findByStatus(LoanStatus status) {
        return loans.values().stream().filter(l -> l.getStatus() == status).toList();
    }

    @Override
    public boolean existsById(LoanId loanId) {
        return loans.containsKey(loanId.getValue());
    }

    @Override
    public void delete(Loan loan) {
        loans.remove(loan.getId().getValue());
    }

    @Override
    public List<Loan> findOverdueLoans() {
        LocalDate today = LocalDate.now();
        return loans.values().stream()
                .filter(l -> l.getMaturityDate() != null && l.getMaturityDate().isBefore(today))
                .toList();
    }
}
