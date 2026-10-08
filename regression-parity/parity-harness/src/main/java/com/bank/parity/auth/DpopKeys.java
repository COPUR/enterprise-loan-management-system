package com.bank.parity.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One EC P-256 proof key per actor, stable for the lifetime of this object (i.e. one run). */
public final class DpopKeys {

    private final Map<String, ECKey> keys = new ConcurrentHashMap<>();

    public ECKey keyFor(String actor) {
        return keys.computeIfAbsent(actor, a -> generate("dpop-" + a));
    }

    /** A throwaway key, for proofs that accompany tokens not bound to any key. */
    public static ECKey ephemeral() {
        return generate("dpop-ephemeral");
    }

    /** RFC 7638 SHA-256 thumbprint, as {@code cnf.jkt} carries it. */
    public static String thumbprint(ECKey key) {
        try {
            return key.computeThumbprint().toString();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ECKey generate(String kid) {
        try {
            return new ECKeyGenerator(Curve.P_256).keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.ES256)
                    .keyID(kid + "-" + java.util.UUID.randomUUID()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
