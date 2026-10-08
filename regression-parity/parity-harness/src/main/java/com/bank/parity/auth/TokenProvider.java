package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;
import java.util.Optional;

/** Access token for an actor calling a given audience (service id, or {@code monolith}). Empty = no header. */
@FunctionalInterface
public interface TokenProvider {

    Optional<String> tokenFor(String actor, Map<String, JsonNode> variables, String audience);

    /** The token with the DPoP key it is bound to, if any. Providers that cannot bind tokens return plain ones. */
    default Optional<AccessToken> accessTokenFor(String actor, Map<String, JsonNode> variables, String audience) {
        return tokenFor(actor, variables, audience).map(AccessToken::bearer);
    }
}
