package com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model.InternalTokenSession;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "internal_token_sessions", schema = "consent_authorization")
public class InternalTokenSessionJpaEntity {

    @Id
    @Column(name = "jti", nullable = false, updatable = false, length = 120)
    private String jti;

    @Column(name = "subject", nullable = false, updatable = false, length = 160)
    private String subject;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected InternalTokenSessionJpaEntity() {
    }

    static InternalTokenSessionJpaEntity fromDomain(InternalTokenSession session) {
        InternalTokenSessionJpaEntity entity = new InternalTokenSessionJpaEntity();
        entity.jti = session.getJti();
        entity.subject = session.getSubject();
        entity.issuedAt = session.getIssuedAt();
        entity.expiresAt = session.getExpiresAt();
        entity.merge(session);
        return entity;
    }

    void merge(InternalTokenSession session) {
        active = session.isActiveFlag();
        revokedAt = session.getRevokedAt();
    }

    InternalTokenSession toDomain() {
        return InternalTokenSession.restore(jti, subject, issuedAt, expiresAt, active, revokedAt);
    }
}
