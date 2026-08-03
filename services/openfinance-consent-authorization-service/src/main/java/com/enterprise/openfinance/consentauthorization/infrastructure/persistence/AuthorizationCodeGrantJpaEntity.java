package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationCodeGrant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "authorization_code_grants", schema = "consent_authorization")
public class AuthorizationCodeGrantJpaEntity {

    @Id
    @Column(name = "code", nullable = false, updatable = false, length = 128)
    private String code;

    @Column(name = "client_id", nullable = false, updatable = false, length = 120)
    private String clientId;

    @Column(name = "redirect_uri", nullable = false, updatable = false, length = 1000)
    private String redirectUri;

    @Column(name = "scope", nullable = false, updatable = false, length = 1000)
    private String scope;

    @Column(name = "consent_id", nullable = false, updatable = false, length = 80)
    private String consentId;

    @Column(name = "code_challenge", nullable = false, updatable = false, length = 128)
    private String codeChallenge;

    @Column(name = "code_challenge_method", nullable = false, updatable = false, length = 16)
    private String codeChallengeMethod;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "consumed", nullable = false)
    private boolean consumed;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected AuthorizationCodeGrantJpaEntity() {
    }

    static AuthorizationCodeGrantJpaEntity fromDomain(AuthorizationCodeGrant grant) {
        AuthorizationCodeGrantJpaEntity entity = new AuthorizationCodeGrantJpaEntity();
        entity.code = grant.getCode();
        entity.clientId = grant.getClientId();
        entity.redirectUri = grant.getRedirectUri();
        entity.scope = grant.getScope();
        entity.consentId = grant.getConsentId();
        entity.codeChallenge = grant.getCodeChallenge();
        entity.codeChallengeMethod = grant.getCodeChallengeMethod();
        entity.issuedAt = grant.getIssuedAt();
        entity.expiresAt = grant.getExpiresAt();
        entity.merge(grant);
        return entity;
    }

    void merge(AuthorizationCodeGrant grant) {
        consumed = grant.isConsumed();
        consumedAt = grant.getConsumedAt();
    }

    AuthorizationCodeGrant toDomain() {
        return AuthorizationCodeGrant.restore(
                code,
                clientId,
                redirectUri,
                scope,
                consentId,
                codeChallenge,
                codeChallengeMethod,
                issuedAt,
                expiresAt,
                consumed,
                consumedAt);
    }
}
