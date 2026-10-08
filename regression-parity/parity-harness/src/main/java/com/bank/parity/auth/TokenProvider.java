package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;
import java.util.Optional;

/** Bearer token for an actor calling a given audience (service id, or {@code monolith}). Empty = no header. */
@FunctionalInterface
public interface TokenProvider {

    Optional<String> tokenFor(String actor, Map<String, JsonNode> variables, String audience);
}
