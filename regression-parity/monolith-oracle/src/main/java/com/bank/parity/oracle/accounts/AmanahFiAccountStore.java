package com.bank.parity.oracle.accounts;

import com.amanahfi.accounts.domain.account.Account;
import com.bank.parity.oracle.events.OracleEventRecorder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-in for the AmanahFi accounts repository (the monolith has none: its accounts context is a JPA
 * entity without a repository, an application service or a controller). Holds the monolith's own
 * {@link Account} aggregates, plus the ledger's counterparty accounts (see {@link AmanahFiJournalController}):
 * the monolith's deposit and withdraw are single-entry, so the other side of every ledger entry is an account
 * the monolith never models; only its id, currency and the view its opening answered are kept.
 * <p>
 * With the parity recorder on, {@link #record} hands an aggregate's event list to it as basis {@code registered}
 * after each aggregate call: the monolith's Account adds plain event objects (AccountCreatedEvent,
 * MoneyDepositedEvent, ...) that nothing in the monolith publishes or clears, and the recorder keeps only the new
 * tail per account. A counterparty is no aggregate and records nothing.
 */
@Component
public class AmanahFiAccountStore {

    static final String AGGREGATE_TYPE = "Account";

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Map<String, AmanahFiAccountController.CounterpartyView> counterparties = new ConcurrentHashMap<>();
    private final ObjectProvider<OracleEventRecorder> recorder;

    public AmanahFiAccountStore(ObjectProvider<OracleEventRecorder> recorder) {
        this.recorder = recorder;
    }

    public Account save(Account account) {
        accounts.put(account.getAccountId(), account);
        record(account);
        return account;
    }

    /** @throws NoSuchElementException unknown id; unmapped, so it surfaces as the oracle's 500 like other monolith errors */
    public Account require(String accountId) {
        Account account = accounts.get(accountId);
        if (account == null) {
            throw new NoSuchElementException("Account not found: " + accountId);
        }
        return account;
    }

    /** Records the events the aggregate registered since the last call (basis registered) when the recorder is on. */
    public void record(Account account) {
        recorder.ifAvailable(r -> r.recordRegistered(AGGREGATE_TYPE, account.getAccountId(), account.getDomainEvents()));
    }

    /** Registers the ledger-side counterparty of the monolith's single-entry movements; same id shape as the monolith's. */
    public AmanahFiAccountController.CounterpartyView registerCounterparty(String currency) {
        String id = "ACC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        AmanahFiAccountController.CounterpartyView view = new AmanahFiAccountController.CounterpartyView(id,
                AmanahFiAccountController.INTERNAL, currency, "ACTIVE");
        counterparties.put(id, view);
        return view;
    }

    public boolean isCounterparty(String accountId) {
        return counterparties.containsKey(accountId);
    }

    /** The view a counterparty's opening answered, for the read-back after it. */
    public Optional<AmanahFiAccountController.CounterpartyView> counterparty(String accountId) {
        return Optional.ofNullable(counterparties.get(accountId));
    }
}
