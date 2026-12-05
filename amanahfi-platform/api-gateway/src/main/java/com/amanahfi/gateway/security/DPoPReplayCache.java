package com.amanahfi.gateway.security;

import java.time.Duration;
import java.time.Instant;

/**
 * Stateful replay protection store for DPoP proof {@code jti} values keyed by {@code (jkt, jti)}.
 */
public interface DPoPReplayCache {

    /**
     * Atomically checks whether {@code (jkt, jti)} is unused at {@code now} and records it for {@code ttl}.
     *
     * @param jkt RFC 7638 JWK SHA-256 thumbprint
     * @param jti DPoP proof JWT ID
     * @param ttl retention duration (>= maxProofAge + clockSkew)
     * @param now current instant
     * @return {@code true} if newly recorded, {@code false} if already seen within TTL or invalid input
     */
    boolean markIfUnused(String jkt, String jti, Duration ttl, Instant now);
}
