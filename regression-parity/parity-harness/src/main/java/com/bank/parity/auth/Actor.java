package com.bank.parity.auth;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who makes a call. Realm roles are lowercase as in the Keycloak realm (customer, banker, loan_officer,
 * admin, service, auditor, compliance_officer).
 *
 * @param subject         fixed {@code sub}
 * @param subjectVariable take {@code sub} from a scenario variable (e.g. the customer id just created)
 * @param clientId        {@code azp}; for Keycloak runs the client used to obtain the token
 * @param dpop            tokens are sender-constrained (RFC 9449): bound to a per-actor EC key via
 *                        {@code cnf.jkt}, and every request on a DPoP route carries a proof signed with it
 * @param scopes          OAuth scopes added to {@code scope} after {@code openid profile}
 * @param keycloak        how the real realm serves this actor ({@code --token-endpoint} only); null = the defaults
 *                        of {@link KeycloakTokenProvider}
 * @param claims          extra string claims the actor's tokens carry (e.g. {@code fbx_client_type}): the local
 *                        issuer adds them, and in Keycloak mode the realm token must carry the same values or the
 *                        actor is not runnable. The claims the issuer owns cannot be set here.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                    boolean anonymous, boolean dpop, List<String> scopes, KeycloakBinding keycloak,
                    Map<String, String> claims) {

    /** Set by the issuer or the realm from the actor's other fields; an actor may not choose them. */
    static final Set<String> ISSUER_CLAIMS = Set.of("iss", "sub", "aud", "azp", "exp", "nbf", "iat", "jti", "scope",
            "cnf", "customer_id", "realm_access", "preferred_username");

    @JsonCreator
    public Actor {
        roles = roles == null ? List.of() : List.copyOf(roles);
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
        claims = claims == null ? Map.of() : Map.copyOf(claims);
        for (String claim : claims.keySet()) {
            if (ISSUER_CLAIMS.contains(claim)) {
                throw new IllegalArgumentException("actor " + name + ": claim " + claim + " is set by the issuer");
            }
        }
    }

    public Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                 boolean anonymous, boolean dpop, List<String> scopes, KeycloakBinding keycloak) {
        this(name, roles, subject, subjectVariable, clientId, anonymous, dpop, scopes, keycloak, null);
    }

    public Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                 boolean anonymous) {
        this(name, roles, subject, subjectVariable, clientId, anonymous, false, List.of());
    }

    public Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                 boolean anonymous, boolean dpop, List<String> scopes) {
        this(name, roles, subject, subjectVariable, clientId, anonymous, dpop, scopes, null);
    }

    Actor named(String newName) {
        return new Actor(newName, roles, subject, subjectVariable, clientId, anonymous, dpop, scopes, keycloak, claims);
    }
}
