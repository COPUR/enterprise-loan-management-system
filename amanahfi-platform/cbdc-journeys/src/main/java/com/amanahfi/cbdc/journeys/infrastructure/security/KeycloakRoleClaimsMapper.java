package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Reads roles the way Keycloak issues them: {@code realm_access.roles} plus
 * {@code resource_access.<clientId>.roles} for this service's client only. Roles granted to
 * other clients are ignored. Non-textual or blank entries are skipped.
 */
public class KeycloakRoleClaimsMapper implements CbdcRoleClaimsMapper {

    private final String clientId;

    public KeycloakRoleClaimsMapper(String clientId) {
        this.clientId = (clientId == null || clientId.isBlank()) ? null : clientId.trim();
    }

    @Override
    public Set<String> rolesFrom(JsonNode claims) {
        Set<String> roles = new LinkedHashSet<>();
        if (claims == null) {
            return Set.of();
        }
        addRoles(claims.path("realm_access").path("roles"), roles);
        if (clientId != null) {
            addRoles(claims.path("resource_access").path(clientId).path("roles"), roles);
        }
        return Set.copyOf(roles);
    }

    private static void addRoles(JsonNode node, Set<String> into) {
        if (node == null || !node.isArray()) {
            return;
        }
        for (JsonNode item : node) {
            if (item.isTextual() && !item.asText().isBlank()) {
                into.add(item.asText().trim());
            }
        }
    }
}
