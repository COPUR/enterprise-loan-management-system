package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

interface AuthorizationCodeGrantJpaRepository extends JpaRepository<AuthorizationCodeGrantJpaEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select grant from AuthorizationCodeGrantJpaEntity grant where grant.code = :code")
    Optional<AuthorizationCodeGrantJpaEntity> findByCodeForUpdate(@Param("code") String code);
}
