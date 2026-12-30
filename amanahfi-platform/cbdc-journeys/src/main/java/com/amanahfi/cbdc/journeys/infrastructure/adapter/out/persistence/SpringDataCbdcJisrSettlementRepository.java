package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SpringDataCbdcJisrSettlementRepository extends JpaRepository<CbdcJisrSettlementEntity, String> {

    Optional<CbdcJisrSettlementEntity> findByCorridorIdAndIdempotencyKey(String corridorId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM CbdcJisrSettlementEntity s WHERE s.settlementId = :settlementId")
    Optional<CbdcJisrSettlementEntity> findByIdForUpdate(@Param("settlementId") String settlementId);

    @Query("""
            SELECT s FROM CbdcJisrSettlementEntity s
            WHERE s.corridorId = :corridorId
            ORDER BY s.createdAt DESC, s.settlementId DESC
            """)
    List<CbdcJisrSettlementEntity> findFirstCorridorPage(
            @Param("corridorId") String corridorId,
            org.springframework.data.domain.Pageable pageable
    );

    @Query("""
            SELECT s FROM CbdcJisrSettlementEntity s
            WHERE s.corridorId = :corridorId
              AND (s.createdAt < :cursorCreatedAt
                   OR (s.createdAt = :cursorCreatedAt AND s.settlementId < :cursorSettlementId))
            ORDER BY s.createdAt DESC, s.settlementId DESC
            """)
    List<CbdcJisrSettlementEntity> findCorridorPageAfterCursor(
            @Param("corridorId") String corridorId,
            @Param("cursorCreatedAt") Instant cursorCreatedAt,
            @Param("cursorSettlementId") String cursorSettlementId,
            org.springframework.data.domain.Pageable pageable
    );
}
