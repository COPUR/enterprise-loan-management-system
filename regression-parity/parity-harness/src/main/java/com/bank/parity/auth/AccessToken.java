package com.bank.parity.auth;

import com.nimbusds.jose.jwk.ECKey;

/**
 * An access token and, for a DPoP-bound token, the private key its {@code cnf.jkt} names. Proofs for requests
 * made with the token must be signed with that key.
 */
public record AccessToken(String value, ECKey dpopKey) {

    public static AccessToken bearer(String value) {
        return new AccessToken(value, null);
    }

    public boolean bound() {
        return dpopKey != null;
    }
}
