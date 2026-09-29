package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The JWS algorithms accepted for DPoP proofs, and the {@code algs} value advertised in every DPoP challenge
 * (RFC 9449 section 7.1: the proof algorithms the resource server supports).
 * <p>
 * FAPI 2.0 (guardrails catalog section 2.A) and XD-15 set PS256 and ES256 as the default; a deployment may
 * change the set only for a controlled client migration. Only RSA and EC algorithms can be configured, because
 * those are the families Spring Security 7's DPoP proof verifier can check; a symmetric, unsigned or unknown
 * algorithm fails startup.
 */
public final class DpopProofAlgorithms {

    static final String PROPERTY = "openfinance.security.resource-server.dpop-proof-algorithms";

    private final Set<JWSAlgorithm> algorithms;
    private final String challengeValue;

    private DpopProofAlgorithms(Set<JWSAlgorithm> configuredOrder) {
        this.algorithms = Set.copyOf(configuredOrder);
        this.challengeValue = String.join(" ", configuredOrder.stream().map(JWSAlgorithm::getName).toList());
    }

    /**
     * @throws IllegalStateException when the list is empty or names an algorithm outside the RSA and EC families
     */
    public static DpopProofAlgorithms of(Collection<String> names) {
        Set<JWSAlgorithm> algorithms = new LinkedHashSet<>();
        for (String name : names == null ? List.<String>of() : names) {
            JWSAlgorithm algorithm = JWSAlgorithm.parse(name == null ? "" : name.strip());
            if (!JWSAlgorithm.Family.RSA.contains(algorithm) && !JWSAlgorithm.Family.EC.contains(algorithm)) {
                throw new IllegalStateException(PROPERTY + " contains an unsupported algorithm; "
                        + "only RSA and EC signature algorithms can verify DPoP proofs");
            }
            algorithms.add(algorithm);
        }
        if (algorithms.isEmpty()) {
            throw new IllegalStateException(PROPERTY + " must name at least one algorithm");
        }
        return new DpopProofAlgorithms(algorithms);
    }

    public boolean permits(JWSAlgorithm algorithm) {
        return algorithm != null && algorithms.contains(algorithm);
    }

    /**
     * The space-separated algorithm names, in configured order, for the challenge's {@code algs} attribute.
     */
    public String challengeValue() {
        return challengeValue;
    }
}
