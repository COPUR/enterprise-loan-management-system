package com.amanahfi.payments.acceptance.support;

import java.util.Set;

public enum AcceptanceOutcome {
    ACCEPTED("accepted", Set.of(200, 201, 202)),
    UNAUTHENTICATED("unauthenticated", Set.of(401)),
    DECLINED("declined", Set.of(402)),
    FORBIDDEN("forbidden", Set.of(403)),
    REJECTED_AS_CONFLICT("rejected as a conflict", Set.of(409)),
    REJECTED("rejected", Set.of(422));

    private final String label;
    private final Set<Integer> httpStatuses;

    AcceptanceOutcome(String label, Set<Integer> httpStatuses) {
        this.label = label;
        this.httpStatuses = httpStatuses;
    }

    public String label() {
        return label;
    }

    public Set<Integer> httpStatuses() {
        return httpStatuses;
    }

    public boolean matches(int statusCode) {
        return httpStatuses.contains(statusCode);
    }

    public static AcceptanceOutcome fromLabel(String raw) {
        for (AcceptanceOutcome value : values()) {
            if (value.label.equals(raw)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unknown acceptance outcome: " + raw);
    }
}
