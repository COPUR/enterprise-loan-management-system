package com.bank.parity.auth;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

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
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                    boolean anonymous, boolean dpop, List<String> scopes, KeycloakBinding keycloak) {

    @JsonCreator
    public Actor {
        roles = roles == null ? List.of() : List.copyOf(roles);
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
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
        return new Actor(newName, roles, subject, subjectVariable, clientId, anonymous, dpop, scopes, keycloak);
    }
}
