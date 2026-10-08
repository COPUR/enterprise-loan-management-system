package com.bank.parity.target;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/** Something that can play an operation: the monolith, or the composed services. */
public interface Target {

    String name();

    /**
     * @param pathParams already rendered path parameters
     * @param body       already rendered request body in neutral (monolith) shape, or null
     * @param variables  scenario variables of this target (for route templates such as currency)
     */
    Exchange execute(String operation, String actor, Map<String, String> pathParams, JsonNode body,
                     Map<String, JsonNode> variables);
}
