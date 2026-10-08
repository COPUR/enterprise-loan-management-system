package com.bank.parity.scenario;

import com.bank.parity.compare.CompareMode;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * One API call, described in neutral (monolith) terms: the operation id is resolved to a concrete
 * method and path per target by its route table.
 *
 * @param captures       variable name to JSON path read from the response, per target
 * @param ignore         extra volatile paths for this step only
 * @param expectStatus   what the oracle must answer; a different oracle status flags the catalog entry
 */
public record Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                   Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus) {

    public Step {
        pathParams = pathParams == null ? Map.of() : Map.copyOf(pathParams);
        captures = captures == null ? Map.of() : Map.copyOf(captures);
        compare = compare == null ? CompareMode.STATUS_AND_BODY : compare;
        ignore = ignore == null ? List.of() : List.copyOf(ignore);
    }
}
