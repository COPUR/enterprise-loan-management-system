package com.amanahfi.cbdc.journeys.domain.model;

/**
 * Immutable, non-shareable owner of a Digital Dirham wallet: exactly one authenticated subject
 * (the access token {@code sub}, e.g. a Keycloak user id). Equality is by value; a wallet holds
 * one owner assigned at opening and there is no API to reassign or share it.
 */
public record CbdcWalletOwner(String subject) {

    public CbdcWalletOwner {
        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException("Wallet owner subject is required");
        }
        if (!subject.equals(subject.strip())) {
            throw new IllegalArgumentException("Wallet owner subject must not carry leading or trailing whitespace");
        }
    }

    public static CbdcWalletOwner of(String subject) {
        return new CbdcWalletOwner(subject);
    }

    /** Exact match against an authenticated caller subject; no trimming or case folding. */
    public boolean isSubject(String callerSubject) {
        return subject.equals(callerSubject);
    }
}
