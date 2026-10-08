package com.bank.parity.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Who makes a call. Realm roles are lowercase as in the Keycloak realm (customer, banker, loan_officer,
 * admin, service, auditor, compliance_officer).
 *
 * @param subject         fixed {@code sub}
 * @param subjectVariable take {@code sub} from a scenario variable (e.g. the customer id just created)
 * @param clientId        {@code azp}; for Keycloak runs the client used to obtain the token
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Actor(String name, List<String> roles, String subject, String subjectVariable, String clientId,
                    boolean anonymous) {

    public Actor {
        roles = roles == null ? List.of() : List.copyOf(roles);
    }
}
