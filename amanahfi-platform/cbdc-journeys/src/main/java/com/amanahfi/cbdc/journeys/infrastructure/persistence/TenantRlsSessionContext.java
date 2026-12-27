package com.amanahfi.cbdc.journeys.infrastructure.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

/**
 * RULE-DB-14 & RULE-SEC-10 helper: applies transaction-local tenant RLS context via parameterized
 * set_config('app.current_tenant', ?, true) and records compliance audit trails in REQUIRES_NEW.
 */
@Component
public class TenantRlsSessionContext {

    private static final String SET_TENANT_SQL = "SELECT set_config('app.current_tenant', ?, true)";

    private final JdbcTemplate jdbcTemplate;

    public TenantRlsSessionContext(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    }

    public void applyTenant(UUID tenantId) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        jdbcTemplate.queryForObject(SET_TENANT_SQL, String.class, tenantId.toString());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordComplianceAudit(
            UUID tenantId, String membershipId, String actorSubject, String action, String resourceRef, String outcome) {
        jdbcTemplate.update(
                "INSERT INTO cbdc_compliance_audit_events (tenant_id, id, membership_id, actor_subject, action, resource_ref, outcome) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                tenantId.toString(),
                UUID.randomUUID().toString(),
                membershipId,
                actorSubject,
                action,
                resourceRef,
                outcome);
    }
}
