package com.bank.parity.auth;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.List;

/**
 * How an actor gets its token from the real realm ({@code --token-endpoint}); the local issuer ignores it.
 * Names only: secrets stay in the environment or in a file, never in the catalog.
 *
 * @param clientIdEnv     env var holding the realm client the actor authenticates as (e.g. {@code PARITY_TPP_CLIENT_ID})
 * @param clientKeyEnv    env var holding that client's private JWK: the actor uses {@code client_credentials} with
 *                        {@code private_key_jwt} client authentication (e.g. {@code PARITY_TPP_PRIVATE_JWK})
 * @param clientKeyFile   a file holding that private JWK, instead of {@code clientKeyEnv}
 * @param scopes          extra scopes asked only from the realm (e.g. the scope that puts the PSU's {@code customer_id}
 *                        on a TPP token)
 * @param linkCustomerId  before each token, set the actor's realm user attribute {@code customer_id} to the actor's
 *                        subject through the admin API (as {@code parity-suite}); for subjects a scenario creates
 */
public record KeycloakBinding(String clientIdEnv, String clientKeyEnv, String clientKeyFile, List<String> scopes,
                              boolean linkCustomerId) {

    private static final String ENV_NAME = "[A-Z][A-Z0-9_]*";

    @JsonCreator
    public KeycloakBinding {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
        if (clientKeyEnv != null && clientKeyFile != null) {
            throw new IllegalArgumentException("keycloak: give clientKeyEnv or clientKeyFile, not both");
        }
        // the catalog names where a secret lives and never holds one, so a bad value is not echoed either
        if (clientIdEnv != null && !clientIdEnv.matches(ENV_NAME)) {
            throw new IllegalArgumentException("keycloak: clientIdEnv is not an environment variable name");
        }
        if (clientKeyEnv != null && !clientKeyEnv.matches(ENV_NAME)) {
            throw new IllegalArgumentException("keycloak: clientKeyEnv is not an environment variable name");
        }
        if ((clientKeyEnv != null || clientKeyFile != null) && clientIdEnv == null) {
            throw new IllegalArgumentException("keycloak: private_key_jwt needs clientIdEnv");
        }
        if (linkCustomerId && (clientKeyEnv != null || clientKeyFile != null)) {
            throw new IllegalArgumentException("keycloak: linkCustomerId is for realm users, not private_key_jwt clients");
        }
    }

    /** The actor authenticates as its own realm client with a signed client assertion. */
    public boolean privateKeyJwt() {
        return clientKeyEnv != null || clientKeyFile != null;
    }
}
