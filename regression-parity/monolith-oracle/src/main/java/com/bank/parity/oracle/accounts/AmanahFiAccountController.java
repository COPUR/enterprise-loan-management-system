package com.bank.parity.oracle.accounts;

import com.amanahfi.accounts.domain.account.Account;
import com.amanahfi.accounts.domain.account.AccountType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;

/**
 * HTTP adapter over the monolith's AmanahFi {@link Account} aggregate, which has no controller of its own.
 * Each endpoint calls one aggregate method ({@code create}, {@code createCbdcWallet}, {@code createStablecoinWallet},
 * {@code withIslamicCompliance}, {@code freeze}, {@code unfreeze}) and answers {@link AccountView}. Domain exceptions
 * are not mapped (500), as for the monolith's other contexts in this oracle. Roles follow the other monolith
 * controllers: staff open and change accounts; a customer reads only their own (403 otherwise).
 * <p>
 * {@code close} answers 501: {@code AccountStatus.CLOSED} exists in the monolith but no {@code Account} method sets
 * it, and the oracle does not invent transitions. {@code accountType: INTERNAL} registers a counterparty for the
 * ledger's double-entry postings (the monolith's deposit and withdraw have none); it is not a monolith account.
 */
@RestController
@RequestMapping("/api/v1/accounts")
public class AmanahFiAccountController {

    static final String INTERNAL = "INTERNAL";
    private static final Set<String> STAFF = Set.of("ROLE_BANKER", "ROLE_ADMIN", "ROLE_SERVICE");

    public record OpenAccountRequest(String customerId, String accountType, String currency, Boolean islamicCompliant,
                                     String stablecoinType) {
    }

    public record FreezeRequest(String reason) {
    }

    /** The ledger-side counterparty: an id and the state the ledger would report; the monolith holds no balance for it. */
    public record CounterpartyView(String accountId, String accountType, String currency, String status) {
    }

    private final AmanahFiAccountStore store;

    public AmanahFiAccountController(AmanahFiAccountStore store) {
        this.store = store;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('BANKER', 'ADMIN')")
    public ResponseEntity<Object> open(@RequestBody OpenAccountRequest request) {
        if (INTERNAL.equals(request.accountType())) {
            return ResponseEntity.status(HttpStatus.CREATED).body(store.registerCounterparty(request.currency()));
        }
        AccountType type = AccountType.valueOf(request.accountType());
        Account account = switch (type) {
            case CBDC_WALLET -> Account.createCbdcWallet(request.customerId());
            case STABLECOIN_WALLET -> Account.createStablecoinWallet(request.customerId(), request.stablecoinType());
            default -> Account.create(request.customerId(), type, request.currency());
        };
        if (Boolean.TRUE.equals(request.islamicCompliant())) {
            account.withIslamicCompliance(true);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(AccountView.of(store.save(account)));
    }

    /**
     * A monolith account as {@link AccountView}; a registered counterparty as the {@link CounterpartyView} its
     * opening answered (staff only: it is nobody's account), so a read-back after either open agrees with the open.
     */
    @GetMapping("/{accountId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'BANKER', 'ADMIN', 'SERVICE')")
    public Object get(@PathVariable String accountId, Authentication authentication) {
        boolean staff = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(STAFF::contains);
        if (store.isCounterparty(accountId)) {
            if (!staff) {
                throw new AccessDeniedException("Customers read only their own accounts");
            }
            return store.counterparty(accountId).orElseThrow();
        }
        Account account = store.require(accountId);
        if (!staff && !account.getCustomerId().equals(authentication.getName())) {
            throw new AccessDeniedException("Customers read only their own accounts");
        }
        return AccountView.of(account);
    }

    @PostMapping("/{accountId}/freeze")
    @PreAuthorize("hasAnyRole('BANKER', 'ADMIN')")
    public AccountView freeze(@PathVariable String accountId, @RequestBody FreezeRequest request) {
        Account account = store.require(accountId);
        account.freeze(request.reason());
        store.record(account);
        return AccountView.of(account);
    }

    /** The monolith's unfreeze takes a reason; the ledger's has no body, so the reason is optional here. */
    @PostMapping("/{accountId}/unfreeze")
    @PreAuthorize("hasAnyRole('BANKER', 'ADMIN')")
    public AccountView unfreeze(@PathVariable String accountId, @RequestBody(required = false) FreezeRequest request) {
        Account account = store.require(accountId);
        account.unfreeze(request == null || request.reason() == null ? "unfrozen" : request.reason());
        store.record(account);
        return AccountView.of(account);
    }

    @PostMapping("/{accountId}/close")
    @PreAuthorize("hasAnyRole('BANKER', 'ADMIN')")
    public ResponseEntity<Map<String, String>> close(@PathVariable String accountId) {
        store.require(accountId);
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(Map.of(
                "code", "NOT_IN_MONOLITH",
                "message", "AmanahFi Account has no close transition (AccountStatus.CLOSED is never set)"));
    }
}
