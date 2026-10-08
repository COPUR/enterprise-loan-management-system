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

    /** As above, with step headers and query parameters. Targets that ignore them may keep the default. */
    default Exchange execute(String operation, String actor, Map<String, String> pathParams, JsonNode body,
                             Map<String, JsonNode> variables, RequestExtras extras) {
        return execute(operation, actor, pathParams, body, variables);
    }
}
