package com.bank.parity.oracle.accounts;

import com.amanahfi.accounts.domain.account.Account;
import com.amanahfi.shared.domain.money.Money;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The ledger's journal entry, played on the monolith: svc-acc-accounts-ledger moves money only through balanced
 * {@code POST /api/v1/journal-entries}; the monolith's {@link Account} moves it through {@code deposit} and
 * {@code withdraw}, one account at a time and with no counter entry. Each CREDIT line is the monolith's deposit
 * and each DEBIT line its withdraw, on the monolith's own {@link Money} (scale 2, HALF_UP, no negatives). A line
 * on a counterparty registered through {@code accountType: INTERNAL} is the side the monolith never books.
 * Lines are applied in order and nothing is rolled back (the monolith has no unit of work here), so the
 * scenarios put the customer line first. There is no reference check: the monolith has no idempotency.
 */
@RestController
@RequestMapping("/api/v1/journal-entries")
public class AmanahFiJournalController {

    public record Line(String accountId, String side, BigDecimal amount) {
    }

    public record JournalEntryRequest(String reference, String currency, String narrative, List<Line> lines) {
    }

    public record JournalEntryView(String reference, String currency, String narrative, List<Line> lines) {
    }

    private final AmanahFiAccountStore store;

    public AmanahFiJournalController(AmanahFiAccountStore store) {
        this.store = store;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'SERVICE')")
    public ResponseEntity<JournalEntryView> post(@RequestBody JournalEntryRequest request) {
        String description = request.narrative() == null ? request.reference() : request.narrative();
        List<Line> booked = new ArrayList<>();
        for (Line line : request.lines()) {
            Money amount = Money.of(line.amount(), request.currency());
            if (!store.isCounterparty(line.accountId())) {
                Account account = store.require(line.accountId());
                switch (line.side()) {
                    case "CREDIT" -> account.deposit(amount, description);
                    case "DEBIT" -> account.withdraw(amount, description);
                    default -> throw new IllegalArgumentException("side must be DEBIT or CREDIT, not " + line.side());
                }
                // the line was applied (deposit and withdraw validate before they register): record its event now, so
                // a later line that fails still leaves this one recorded, as the monolith leaves it booked
                store.record(account);
            }
            booked.add(new Line(line.accountId(), line.side(), amount.getAmount()));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new JournalEntryView(request.reference(), request.currency(), request.narrative(), booked));
    }
}
