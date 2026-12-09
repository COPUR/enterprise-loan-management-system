package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Set;

/**
 * Authorization port: turns verified access-token claims into role names. The default adapter is
 * {@link KeycloakRoleClaimsMapper}; a future IAM integration can swap it without touching controllers.
 */
@FunctionalInterface
public interface CbdcRoleClaimsMapper {

    Set<String> rolesFrom(JsonNode verifiedClaims);
}
