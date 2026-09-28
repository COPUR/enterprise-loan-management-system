package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface ConsentJpaRepository extends JpaRepository<ConsentJpaEntity, String> {

    List<ConsentJpaEntity> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    /**
     * {@code SELECT ... FOR UPDATE} on PostgreSQL: the expiry sweep's {@code SKIP LOCKED} claim passes over the
     * row and a code exchange's share lock waits for the command to commit. {@code @Version} stays the backstop.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select consent from ConsentJpaEntity consent where consent.consentId = :consentId")
    Optional<ConsentJpaEntity> findByIdForUpdate(@Param("consentId") String consentId);

    /**
     * {@code SELECT ... FOR SHARE} on PostgreSQL: it conflicts with the row lock of a revoke (and of every other
     * consent command), so issuance and revocation of the same consent serialize, while concurrent issuances share.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select consent from ConsentJpaEntity consent where consent.consentId = :consentId")
    Optional<ConsentJpaEntity> findByIdForShare(@Param("consentId") String consentId);
}
