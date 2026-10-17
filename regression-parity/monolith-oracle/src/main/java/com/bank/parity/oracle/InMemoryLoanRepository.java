package com.bank.parity.oracle;

import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.parity.oracle.events.OracleEventRecorder;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stand-in for OptimizedLoanRepository, which cannot persist: {@code Loan} has no JPA mapping, so every
 * monolith write would fail with "Unknown entity". Keeps the aggregate as the monolith's service left it,
 * events included: the monolith publishes and clears nothing for loans (F7), so neither does this. With the
 * parity recorder on, each save hands the aggregate's event list over as basis {@code registered}; the
 * recorder keeps only the new tail.
 */
@Repository
public class InMemoryLoanRepository implements LoanRepository {

    static final String AGGREGATE_TYPE = "Loan";

    private final Map<String, Loan> loans = new ConcurrentHashMap<>();
    private final ObjectProvider<OracleEventRecorder> recorder;

    public InMemoryLoanRepository(ObjectProvider<OracleEventRecorder> recorder) {
        this.recorder = recorder;
    }

    @Override
    public Loan save(Loan loan) {
        loans.put(loan.getId().getValue(), loan);
        recorder.ifAvailable(r -> r.recordRegistered(AGGREGATE_TYPE, loan.getId().getValue(), loan.getDomainEvents()));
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
