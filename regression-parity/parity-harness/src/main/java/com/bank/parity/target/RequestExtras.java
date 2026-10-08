package com.bank.parity.target;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-step request additions: headers (override route headers of the same name, case-insensitively; an
 * {@code Authorization} header here replaces the actor's token, a {@code DPoP} header the generated proof, and an
 * empty value drops the header from the request) and query parameters (sent in order,
 * URL-encoded). Values are templates rendered against the target's variables.
 */
public record RequestExtras(Map<String, String> headers, Map<String, String> query) {

    public static final RequestExtras NONE = new RequestExtras(Map.of(), Map.of());

    public RequestExtras {
        headers = headers == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        query = query == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(query));
    }
}
