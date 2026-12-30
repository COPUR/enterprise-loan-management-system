package com.amanahfi.cbdc.journeys.infrastructure.security;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * RULE-SEC-11 fail-closed tenant resolution guard:
 * resolves signed IAM tenant_id claim first; otherwise validates X-Tenant-Id against active
 * (provider, subject_id) membership, rejecting malformed or unauthorized tenants with HTTP 403,
 * and always clears ThreadLocal context in finally.
 */
public final class TenantResolutionGuard {

    public static final String TENANT_CLAIM = "tenant_id";
    public static final String TENANT_HEADER = "X-Tenant-Id";
    public static final int FORBIDDEN_STATUS = 403;

    private static final ThreadLocal<UUID> CURRENT_TENANT = new ThreadLocal<>();

    private TenantResolutionGuard() {
    }

    public static UUID resolveTenant(
            Map<String, Object> signedClaims,
            String headerTenantId,
            String provider,
            String subjectId,
            BiPredicate<String, UUID> activeMembershipChecker) {
        Object claimVal = signedClaims != null ? signedClaims.get(TENANT_CLAIM) : null;
        if (claimVal != null && !claimVal.toString().isBlank()) {
            return parseUuidOrForbid(claimVal.toString());
        }
        if (headerTenantId == null || headerTenantId.isBlank()) {
            throw new TenantAccessDeniedException(FORBIDDEN_STATUS, "Missing tenant context");
        }
        UUID candidate = parseUuidOrForbid(headerTenantId.trim());
        String memberKey = (provider == null ? "" : provider) + ":" + (subjectId == null ? "" : subjectId);
        if (activeMembershipChecker == null || !activeMembershipChecker.test(memberKey, candidate)) {
            throw new TenantAccessDeniedException(FORBIDDEN_STATUS, "Caller is not an active member of tenant");
        }
        return candidate;
    }

    public static void runWithTenant(UUID tenantId, Runnable action) {
        CURRENT_TENANT.set(tenantId);
        try {
            action.run();
        } finally {
            CURRENT_TENANT.remove();
        }
    }

    public static Optional<UUID> currentTenant() {
        return Optional.ofNullable(CURRENT_TENANT.get());
    }

    private static UUID parseUuidOrForbid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new TenantAccessDeniedException(FORBIDDEN_STATUS, "Malformed tenant_id");
        }
    }

    public static final class TenantAccessDeniedException extends RuntimeException {
        private final int status;

        public TenantAccessDeniedException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
