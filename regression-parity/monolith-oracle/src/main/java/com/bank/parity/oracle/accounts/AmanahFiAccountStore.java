package com.bank.parity.oracle.accounts;

import com.amanahfi.accounts.domain.account.Account;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-in for the AmanahFi accounts repository (the monolith has none: its accounts context is a JPA
 * entity without a repository, an application service or a controller). Holds the monolith's own
 * {@link Account} aggregates, plus the ids of the ledger's counterparty accounts (see
 * {@link AmanahFiJournalController}): the monolith's deposit and withdraw are single-entry, so the other side of
 * every ledger entry is an account the monolith never models.
 */
@Component
public class AmanahFiAccountStore {

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Set<String> counterparties = ConcurrentHashMap.newKeySet();

    public Account save(Account account) {
        accounts.put(account.getAccountId(), account);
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

    /** Registers the ledger-side counterparty of the monolith's single-entry movements; same id shape as the monolith's. */
    public String registerCounterparty() {
        String id = "ACC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        counterparties.add(id);
        return id;
    }

    public boolean isCounterparty(String accountId) {
        return counterparties.contains(accountId);
    }
}
