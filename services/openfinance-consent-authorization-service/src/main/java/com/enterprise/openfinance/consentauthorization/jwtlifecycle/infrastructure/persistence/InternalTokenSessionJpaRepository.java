package com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

interface InternalTokenSessionJpaRepository extends JpaRepository<InternalTokenSessionJpaEntity, String> {

    boolean existsByJtiAndActiveTrueAndExpiresAtAfter(String jti, Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update InternalTokenSessionJpaEntity session
               set session.active = false, session.revokedAt = :revokedAt
             where session.subject = :subject and session.active = true
            """)
    int deactivateAllForSubject(@Param("subject") String subject, @Param("revokedAt") Instant revokedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update InternalTokenSessionJpaEntity session
               set session.active = false, session.revokedAt = :revokedAt
             where session.jti = :jti and session.active = true
            """)
    int deactivate(@Param("jti") String jti, @Param("revokedAt") Instant revokedAt);
}
